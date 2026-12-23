package org.vcell.client.undo;

import cbit.vcell.resource.ResourceUtil;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Recovery versions: copies of open documents that VCell writes to the local disk by itself (on save, every few minutes
 * while there are unsaved edits, when undo steps fall off the end of the history, and on closing without saving), so an
 * edit is never simply gone. They are listed in a document's Version History, and offered after a crash.
 * <br/>
 * Layout, under <code>~/.vcell/recovery</code>: one folder per document, holding <code>index.json</code> (its versions, and
 * which windows of which VCell have it open), <code>versions/&lt;id&gt;.vcml.gz</code> (each version's VCML without its image
 * pixels) and <code>images/&lt;hash&gt;.bin</code> (the pixels, shared by all of the document's versions).
 * <br/>
 * Retention: per document the newest <code>maxVersionsPerDocument</code> and none older than <code>maxAge</code>; in all at
 * most <code>maxTotalBytes</code>, dropping the documents least recently written first. A document open in a running VCell
 * is never pruned away entirely, nor is work that is still to be offered after a crash.
 * <br/>
 * Two VCells can run at once: whatever changes an index does so under a lock on <code>.lock</code>.
 */
public class RecoveryStore {
	private static final Logger lg = LogManager.getLogger(RecoveryStore.class);
	private static final String INDEX_FILE = "index.json";
	private static final String LOCK_FILE = ".lock";
	private static final String VERSIONS_FOLDER = "versions";
	private static final String IMAGES_FOLDER = "images";
	private static final String VERSION_SUFFIX = ".vcml.gz";
	private static final String IMAGE_SUFFIX = ".bin";
	private static final byte IMAGE_AS_BINARY = 1;
	private static final byte IMAGE_AS_TEXT = 0;
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** How much the store keeps. */
	public record Retention(int maxVersionsPerDocument, Duration maxAge, long maxTotalBytes) {
		public static final Retention DEFAULT = new Retention(20, Duration.ofDays(30), 500L * 1024 * 1024);
	}

	/** A VCell that is, or was, running. */
	public static final class OpenSession {
		long pid;
		long startMillis; // when that process started, 0 if unknown: a pid alone may have been reused

		OpenSession(long pid, long startMillis){
			this.pid = pid;
			this.startMillis = startMillis;
		}

		static OpenSession current(){
			ProcessHandle self = ProcessHandle.current();
			return new OpenSession(self.pid(), self.info().startInstant().map(Instant::toEpochMilli).orElse(0L));
		}

		/** @return whether this session's process is still running */
		static boolean isAlive(OpenSession session){
			Optional<ProcessHandle> process = ProcessHandle.of(session.pid);
			if (process.isEmpty() || !process.get().isAlive()) return false;
			if (0 == session.startMillis) return true;
			return process.get().info().startInstant().map(start -> start.toEpochMilli() == session.startMillis).orElse(true);
		}
	}

	// index.json, as Gson reads and writes it
	private static final class Index {
		String documentType;
		String documentName;
		List<OpenWindow> openWindows = new ArrayList<>();
		List<VersionEntry> versions = new ArrayList<>();
	}

	// a window that has the document open; if its VCell is gone, one that never closed it
	private static final class OpenWindow {
		String windowId;
		OpenSession session;
	}

	private static final class VersionEntry {
		String id;
		String windowId;
		long savedAtMillis;
		String reason;
		String label;
		String documentName;
		List<String> images = new ArrayList<>();
	}

	private static final Comparator<VersionEntry> OLDEST_FIRST = Comparator.comparingLong((VersionEntry entry) -> entry.savedAtMillis)
			.thenComparing(entry -> entry.id);

	private static RecoveryStore sharedStore = null;

	private final Path root;
	private final Clock clock;
	private final Retention retention;
	private final OpenSession thisSession;
	private final Predicate<OpenSession> sessionAlive;
	private final ExecutorService writer = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "recovery-version-writer");
		thread.setDaemon(true);
		return thread;
	});

	/** @return the store of this user's VCell, under <code>~/.vcell/recovery</code> */
	public static synchronized RecoveryStore shared(){
		if (null == RecoveryStore.sharedStore) {
			Path root = new File(ResourceUtil.getVcellHome(), "recovery").toPath();
			RecoveryStore.sharedStore = new RecoveryStore(root, Clock.systemUTC(), Retention.DEFAULT, OpenSession.current(), OpenSession::isAlive);
			// VCell exits with System.exit right after closing its windows: finish the versions closing them wrote
			RecoveryStore store = RecoveryStore.sharedStore;
			Runtime.getRuntime().addShutdownHook(new Thread(() -> store.finishWrites(10), "recovery-version-flush"));
		}
		return RecoveryStore.sharedStore;
	}

	RecoveryStore(Path root, Clock clock, Retention retention, OpenSession thisSession, Predicate<OpenSession> sessionAlive){
		this.root = root;
		this.clock = clock;
		this.retention = retention;
		this.thisSession = thisSession;
		this.sessionAlive = sessionAlive;
	}

	/**
	 * Writes a recovery version in the background, in the order asked; failures are logged, never shown.
	 * @param document which document
	 * @param vcml     its VCML (with keys)
	 * @param reason   why
	 * @param label    the last edit it holds, or null
	 */
	public void writeLater(RecoveryDocument document, String vcml, RecoveryReason reason, String label){
		this.writer.execute(() -> {
			try {
				this.write(document, vcml, reason, label);
			} catch (IOException | RuntimeException notWritten) {
				lg.warn("could not write a recovery version of " + document.documentName(), notWritten);
			}
		});
	}

	/** Runs after every write asked for so far: for an action that must see them, such as listing versions. */
	public void afterWrites(Runnable action){
		this.writer.execute(action);
	}

	/**
	 * Lets the writes asked for so far finish, and takes no more.
	 * @param timeoutSeconds how long to wait at most
	 */
	void finishWrites(long timeoutSeconds){
		this.writer.shutdown();
		try {
			if (this.writer.awaitTermination(timeoutSeconds, TimeUnit.SECONDS)) return;
			lg.warn("recovery versions were still being written when VCell exited");
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
		}
	}

	/** Writes a recovery version now; see <code>writeLater</code>. */
	public synchronized RecoveryVersion write(RecoveryDocument document, String vcml, RecoveryReason reason, String label) throws IOException{
		try (Closeable lock = this.lockStore()) {
			return this.writeLocked(document, vcml, reason, label);
		}
	}

	private RecoveryVersion writeLocked(RecoveryDocument document, String vcml, RecoveryReason reason, String label) throws IOException{
		Path documentFolder = this.documentFolder(document.key());
		Files.createDirectories(documentFolder.resolve(VERSIONS_FOLDER));
		Files.createDirectories(documentFolder.resolve(IMAGES_FOLDER));
		Index index = this.readIndexToChange(document.key());
		VersionEntry entry = new VersionEntry();
		Instant now = this.clock.instant();
		entry.id = this.newVersionId(index, now);
		entry.savedAtMillis = now.toEpochMilli();
		entry.windowId = document.windowId();
		entry.reason = reason.name();
		entry.label = label;
		entry.documentName = document.documentName();
		String residual = this.liftImages(documentFolder, vcml, entry.images);
		RecoveryStore.writeAtomically(documentFolder.resolve(VERSIONS_FOLDER).resolve(entry.id + VERSION_SUFFIX),
				RecoveryStore.gzip(residual.getBytes(StandardCharsets.UTF_8)));
		index.documentType = document.documentType();
		index.documentName = document.documentName();
		index.versions.add(entry);
		this.writeIndex(document.key(), index);
		this.pruneDocument(document.key());
		this.pruneToTotalSize();
		return this.toVersion(document.key(), index, entry);
	}

	/** @return a document's recovery versions, newest first */
	public synchronized List<RecoveryVersion> versions(String documentKey){
		Index index = this.readIndex(documentKey);
		List<RecoveryVersion> versions = new ArrayList<>();
		for (VersionEntry entry : index.versions) versions.add(this.toVersion(documentKey, index, entry));
		versions.sort(Comparator.comparing(RecoveryVersion::savedAt).thenComparing(RecoveryVersion::id).reversed());
		return versions;
	}

	/** @return a recovery version's VCML, its images put back */
	public synchronized String read(RecoveryVersion version) throws IOException{
		Path documentFolder = this.documentFolder(version.documentKey());
		Path versionFile = documentFolder.resolve(VERSIONS_FOLDER).resolve(version.id() + VERSION_SUFFIX);
		String residual = new String(RecoveryStore.gunzip(Files.readAllBytes(versionFile)), StandardCharsets.UTF_8);
		Matcher matcher = ImagePool.IMAGE_DATA.matcher(residual);
		StringBuilder vcml = new StringBuilder(residual.length());
		while (matcher.find()) {
			String payload = this.payloadFor(documentFolder, matcher.group(2));
			matcher.appendReplacement(vcml, Matcher.quoteReplacement(matcher.group(1) + payload + matcher.group(3)));
		}
		matcher.appendTail(vcml);
		return vcml.toString();
	}

	// an image element's content as written: a reference read back from its image file, anything else as is
	private String payloadFor(Path documentFolder, String content) throws IOException{
		if (!content.startsWith(ImagePool.REFERENCE_PREFIX)) return content;
		return this.readImage(documentFolder, content.substring(ImagePool.REFERENCE_PREFIX.length())).payload();
	}

	/**
	 * Notes that a window of this VCell has the document open, so a crash can be told from a clean close. A window that
	 * takes over the id of one a crash left behind (<code>RecoveryDocument.windowId</code>) replaces it, so its work is no
	 * longer offered.
	 */
	public synchronized void markOpen(RecoveryDocument document){
		this.changeIndex(document.key(), index -> {
			OpenWindow openWindow = new OpenWindow();
			openWindow.windowId = document.windowId();
			openWindow.session = this.thisSession;
			index.openWindows.removeIf(other -> document.windowId().equals(other.windowId));
			index.openWindows.add(openWindow);
			index.documentType = document.documentType();
			index.documentName = document.documentName();
			return true;
		});
	}

	/** Notes that the document's window closed normally; other windows that have it open stay as they are. */
	public synchronized void markClosed(RecoveryDocument document){
		this.forgetWindow(document.key(), document.windowId());
	}

	/** Never offers this unsaved work again; it stays in the document's Version History. */
	public synchronized void stopOffering(RecoveryVersion version){
		this.forgetWindow(version.documentKey(), version.windowId());
	}

	private void forgetWindow(String documentKey, String windowId){
		if (!Files.isDirectory(this.documentFolder(documentKey))) return;
		this.changeIndex(documentKey, index -> index.openWindows.removeIf(openWindow -> windowId.equals(openWindow.windowId)));
	}

	/**
	 * @return for each window whose VCell stopped without closing it, and whose newest recovery version holds edits that
	 * were never saved, that version; newest first
	 */
	public synchronized List<RecoveryVersion> unclosedWork(){
		List<RecoveryVersion> unclosed = new ArrayList<>();
		for (String documentKey : this.documentKeys()) unclosed.addAll(this.unclosedWork(documentKey, this.readIndex(documentKey)));
		unclosed.sort(Comparator.comparing(RecoveryVersion::savedAt).reversed());
		return unclosed;
	}

	private List<RecoveryVersion> unclosedWork(String documentKey, Index index){
		List<RecoveryVersion> unclosed = new ArrayList<>();
		for (OpenWindow openWindow : index.openWindows) {
			if (this.isRunning(openWindow)) continue;
			VersionEntry newest = RecoveryStore.newestWork(index, openWindow.windowId);
			if (null == newest) continue;
			RecoveryVersion version = this.toVersion(documentKey, index, newest);
			if (version.reason().isUnsavedWork()) unclosed.add(version);
		}
		return unclosed;
	}

	// what a window last kept of the document. A step that fell off the undo history is old work written late, so it
	// counts only when there is nothing else
	private static VersionEntry newestWork(Index index, String windowId){
		Comparator<VersionEntry> byWorth = Comparator.<VersionEntry, Boolean>comparing(entry -> !RecoveryReason.UNDO_OVERFLOW.name().equals(entry.reason))
				.thenComparing(RecoveryStore.OLDEST_FIRST);
		return index.versions.stream().filter(entry -> windowId.equals(entry.windowId)).max(byWorth).orElse(null);
	}

	/**
	 * Applies the retention rules to every document, and forgets windows that a VCell now gone had open and that have no
	 * unsaved work to offer.
	 */
	public synchronized void prune(){
		for (String documentKey : this.documentKeys()) {
			this.changeIndex(documentKey, index -> index.openWindows.removeIf(openWindow -> !this.hasWorkOrIsRunning(index, openWindow)));
		}
		try (Closeable lock = this.lockStore()) {
			for (String documentKey : this.documentKeys()) this.pruneDocument(documentKey);
			this.pruneToTotalSize();
		} catch (IOException notPruned) {
			lg.warn("could not prune the recovery versions", notPruned);
		}
	}

	private boolean hasWorkOrIsRunning(Index index, OpenWindow openWindow){
		if (this.isRunning(openWindow)) return true;
		VersionEntry newest = RecoveryStore.newestWork(index, openWindow.windowId);
		return null != newest && RecoveryStore.reasonOf(newest).isUnsavedWork();
	}

	// changes a document's index under the lock, writing it if the change says it did something; drops a document left
	// with neither a version nor a window
	private void changeIndex(String documentKey, Predicate<Index> change){
		try (Closeable lock = this.lockStore()) {
			Index index = this.readIndexToChange(documentKey);
			if (change.test(index)) this.writeIndex(documentKey, index);
			if (index.versions.isEmpty() && index.openWindows.isEmpty()) RecoveryStore.deleteTree(this.documentFolder(documentKey));
		} catch (IOException notChanged) {
			lg.warn("could not update the recovery index of " + documentKey, notChanged);
		}
	}

	// ---------- retention

	private void pruneDocument(String documentKey){
		Path documentFolder = this.documentFolder(documentKey);
		Index index = this.readIndex(documentKey);
		index.versions.sort(RecoveryStore.OLDEST_FIRST.reversed());
		long oldestKept = this.clock.instant().minus(this.retention.maxAge()).toEpochMilli();
		boolean keepOne = this.isOpenNow(index);
		Set<String> stillOffered = new HashSet<>();
		for (RecoveryVersion version : this.unclosedWork(documentKey, index)) stillOffered.add(version.id());
		List<VersionEntry> kept = new ArrayList<>();
		List<VersionEntry> dropped = new ArrayList<>();
		for (VersionEntry entry : index.versions) {
			boolean withinCount = kept.size() < this.retention.maxVersionsPerDocument();
			boolean withinAge = entry.savedAtMillis >= oldestKept;
			if ((withinCount && withinAge) || (keepOne && kept.isEmpty()) || stillOffered.contains(entry.id)) kept.add(entry);
			else dropped.add(entry);
		}
		if (dropped.isEmpty()) return;
		index.versions = kept;
		if (kept.isEmpty() && index.openWindows.isEmpty()) {
			RecoveryStore.deleteTree(documentFolder);
			return;
		}
		this.writeIndexQuietly(documentKey, index);
		for (VersionEntry entry : dropped) {
			RecoveryStore.deleteQuietly(documentFolder.resolve(VERSIONS_FOLDER).resolve(entry.id + VERSION_SUFFIX));
		}
		this.deleteUnusedImages(documentFolder, kept);
	}

	// drops whole documents, least recently written first, until the store fits; documents open now stay
	private void pruneToTotalSize(){
		List<String> documentKeys = new ArrayList<>(this.documentKeys());
		long totalBytes = 0;
		for (String documentKey : documentKeys) totalBytes += RecoveryStore.treeSize(this.documentFolder(documentKey));
		if (totalBytes <= this.retention.maxTotalBytes()) return;
		documentKeys.sort(Comparator.comparingLong(this::newestWriteMillis));
		for (String documentKey : documentKeys) {
			if (totalBytes <= this.retention.maxTotalBytes()) return;
			if (this.isOpenNow(this.readIndex(documentKey))) continue;
			Path documentFolder = this.documentFolder(documentKey);
			totalBytes -= RecoveryStore.treeSize(documentFolder);
			RecoveryStore.deleteTree(documentFolder);
		}
	}

	private long newestWriteMillis(String documentKey){
		return this.readIndex(documentKey).versions.stream().mapToLong(entry -> entry.savedAtMillis).max().orElse(0L);
	}

	private void deleteUnusedImages(Path documentFolder, List<VersionEntry> kept){
		Set<String> used = new HashSet<>();
		for (VersionEntry entry : kept) used.addAll(entry.images);
		try (Stream<Path> images = Files.list(documentFolder.resolve(IMAGES_FOLDER))) {
			images.filter(image -> !used.contains(RecoveryStore.stem(image, IMAGE_SUFFIX))).forEach(RecoveryStore::deleteQuietly);
		} catch (IOException noImages) {
			// nothing to delete
		}
	}

	private boolean isOpenNow(Index index){
		return index.openWindows.stream().anyMatch(this::isRunning);
	}

	// a window of a running VCell: this one, or another
	private boolean isRunning(OpenWindow openWindow){
		OpenSession session = openWindow.session;
		if (session.pid == this.thisSession.pid && session.startMillis == this.thisSession.startMillis) return true;
		return this.sessionAlive.test(session);
	}

	// ---------- images

	// replaces each image's pixels with a reference to its file, writing the files not there yet
	private String liftImages(Path documentFolder, String vcml, List<String> imageHashes) throws IOException{
		Matcher matcher = ImagePool.IMAGE_DATA.matcher(vcml);
		StringBuilder residual = new StringBuilder(vcml.length());
		while (matcher.find()) {
			String payload = matcher.group(2);
			String imageHash = ImagePool.hashOf(payload);
			Path imageFile = documentFolder.resolve(IMAGES_FOLDER).resolve(imageHash + IMAGE_SUFFIX);
			if (!Files.exists(imageFile)) RecoveryStore.writeImage(imageFile, payload);
			imageHashes.add(imageHash);
			matcher.appendReplacement(residual, Matcher.quoteReplacement(matcher.group(1) + ImagePool.REFERENCE_PREFIX + imageHash + matcher.group(3)));
		}
		matcher.appendTail(residual);
		return residual.toString();
	}

	// one byte saying how the pixels are stored, then the stored bytes
	private static void writeImage(Path imageFile, String payload) throws IOException{
		ImagePool.Entry entry = ImagePool.entryFor(payload);
		byte[] stored = new byte[entry.storedBytes.length + 1];
		stored[0] = entry.storedAsBinary ? IMAGE_AS_BINARY : IMAGE_AS_TEXT;
		System.arraycopy(entry.storedBytes, 0, stored, 1, entry.storedBytes.length);
		RecoveryStore.writeAtomically(imageFile, stored);
	}

	private ImagePool.Entry readImage(Path documentFolder, String imageHash) throws IOException{
		byte[] stored = Files.readAllBytes(documentFolder.resolve(IMAGES_FOLDER).resolve(imageHash + IMAGE_SUFFIX));
		byte[] imageBytes = new byte[stored.length - 1];
		System.arraycopy(stored, 1, imageBytes, 0, imageBytes.length);
		return new ImagePool.Entry(imageBytes, IMAGE_AS_BINARY == stored[0]);
	}

	// ---------- index and files

	private RecoveryVersion toVersion(String documentKey, Index index, VersionEntry entry){
		return new RecoveryVersion(documentKey, entry.id, Instant.ofEpochMilli(entry.savedAtMillis), RecoveryStore.reasonOf(entry),
				entry.label, null != entry.documentName ? entry.documentName : index.documentName, index.documentType, entry.windowId);
	}

	private static RecoveryReason reasonOf(VersionEntry entry){
		try {
			return RecoveryReason.valueOf(entry.reason);
		} catch (IllegalArgumentException | NullPointerException unknownReason) {
			return RecoveryReason.AUTOSAVE; // written by a later VCell
		}
	}

	private String newVersionId(Index index, Instant now){
		Set<String> taken = new HashSet<>();
		for (VersionEntry entry : index.versions) taken.add(entry.id);
		String id = Long.toString(now.toEpochMilli());
		for (int suffix = 2; taken.contains(id); suffix++) id = now.toEpochMilli() + "-" + suffix;
		return id;
	}

	private List<String> documentKeys(){
		if (!Files.isDirectory(this.root)) return List.of();
		try (Stream<Path> folders = Files.list(this.root)) {
			return folders.filter(folder -> Files.isRegularFile(folder.resolve(INDEX_FILE)))
					.map(folder -> folder.getFileName().toString()).toList();
		} catch (IOException unreadable) {
			lg.warn("could not list recovery versions", unreadable);
			return List.of();
		}
	}

	private Path documentFolder(String documentKey){
		if (documentKey.contains("/") || documentKey.contains("\\") || documentKey.startsWith(".")) {
			throw new IllegalArgumentException("not a document key: " + documentKey);
		}
		return this.root.resolve(documentKey);
	}

	// to look at only: an index that can't be read counts as empty
	private Index readIndex(String documentKey){
		try {
			return this.parseIndex(documentKey);
		} catch (IOException | JsonParseException unreadable) {
			lg.warn("could not read the recovery index of " + documentKey, unreadable);
			return new Index();
		}
	}

	// to change and write back: one that can't be read now must not be replaced by an empty one, and one that makes no
	// sense is put aside rather than overwritten
	private Index readIndexToChange(String documentKey) throws IOException{
		try {
			return this.parseIndex(documentKey);
		} catch (JsonParseException damaged) {
			Path indexFile = this.documentFolder(documentKey).resolve(INDEX_FILE);
			lg.warn("putting aside a damaged " + indexFile, damaged);
			Files.move(indexFile, indexFile.resolveSibling(INDEX_FILE + ".damaged"), StandardCopyOption.REPLACE_EXISTING);
			return new Index();
		}
	}

	private Index parseIndex(String documentKey) throws IOException{
		Path indexFile = this.documentFolder(documentKey).resolve(INDEX_FILE);
		if (!Files.isRegularFile(indexFile)) return new Index();
		Index index = GSON.fromJson(Files.readString(indexFile, StandardCharsets.UTF_8), Index.class);
		if (null == index) throw new JsonParseException("empty " + indexFile);
		if (null == index.versions) index.versions = new ArrayList<>();
		if (null == index.openWindows) index.openWindows = new ArrayList<>();
		index.openWindows.removeIf(openWindow -> null == openWindow.windowId || null == openWindow.session);
		for (VersionEntry entry : index.versions) {
			if (null == entry.images) entry.images = new ArrayList<>();
			if (null == entry.windowId) entry.windowId = ""; // written before windows had ids
		}
		return index;
	}

	// keeps other VCells off the store's indexes until closed. Where files can't be locked (some network folders), VCell
	// goes on without: losing an entry when two VCells write at once is better than keeping no versions at all
	private Closeable lockStore() throws IOException{
		Files.createDirectories(this.root);
		FileChannel lockChannel = FileChannel.open(this.root.resolve(LOCK_FILE), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
		try {
			lockChannel.lock();
		} catch (IOException noLocks) {
			lg.warn("could not lock the recovery versions", noLocks);
		}
		return lockChannel; // closing it releases the lock
	}

	private void writeIndex(String documentKey, Index index) throws IOException{
		Path documentFolder = this.documentFolder(documentKey);
		Files.createDirectories(documentFolder);
		RecoveryStore.writeAtomically(documentFolder.resolve(INDEX_FILE), GSON.toJson(index).getBytes(StandardCharsets.UTF_8));
	}

	private void writeIndexQuietly(String documentKey, Index index){
		try {
			this.writeIndex(documentKey, index);
		} catch (IOException notWritten) {
			lg.warn("could not update the recovery index of " + documentKey, notWritten);
		}
	}

	// to a file beside it first, and onto the disk, so a crash or a power cut mid-write leaves the old file or the new
	// one, never half of one
	private static void writeAtomically(Path file, byte[] bytes) throws IOException{
		Path partial = file.resolveSibling(file.getFileName() + ".partial");
		try (FileChannel channel = FileChannel.open(partial, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
			ByteBuffer unwritten = ByteBuffer.wrap(bytes);
			while (unwritten.hasRemaining()) channel.write(unwritten);
			channel.force(true);
		}
		try {
			Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException noAtomicMove) {
			Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	private static String stem(Path file, String suffix){
		String name = file.getFileName().toString();
		return name.endsWith(suffix) ? name.substring(0, name.length() - suffix.length()) : name;
	}

	private static long treeSize(Path folder){
		try (Stream<Path> files = Files.walk(folder)) {
			return files.filter(Files::isRegularFile).mapToLong(file -> file.toFile().length()).sum();
		} catch (IOException | UncheckedIOException unreadable) {
			return 0;
		}
	}

	private static void deleteTree(Path folder){
		if (!Files.exists(folder)) return;
		try (Stream<Path> files = Files.walk(folder)) {
			files.sorted(Comparator.reverseOrder()).forEach(RecoveryStore::deleteQuietly);
		} catch (IOException | UncheckedIOException undeletable) {
			lg.warn("could not delete " + folder, undeletable);
		}
	}

	private static void deleteQuietly(Path file){
		try {
			Files.deleteIfExists(file);
		} catch (IOException undeletable) {
			lg.warn("could not delete " + file, undeletable);
		}
	}

	private static byte[] gzip(byte[] uncompressed) throws IOException{
		ByteArrayOutputStream compressed = new ByteArrayOutputStream(Math.max(64, uncompressed.length / 8));
		try (OutputStream gzip = new GZIPOutputStream(compressed)) {
			gzip.write(uncompressed);
		}
		return compressed.toByteArray();
	}

	private static byte[] gunzip(byte[] compressed) throws IOException{
		try (InputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
			return gzip.readAllBytes();
		}
	}
}

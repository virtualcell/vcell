package org.vcell.client.undo;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;

@Tag("Fast")
public class RecoveryStoreTest {
	private static final RecoveryDocument MODEL = new RecoveryDocument("biomodel-branch-42", "BioModel", "Model A", "window-1");
	private static final RecoveryStore.OpenSession THIS_SESSION = new RecoveryStore.OpenSession(1000, 1);
	private static final RecoveryStore.OpenSession CRASHED_SESSION = new RecoveryStore.OpenSession(2000, 2);
	private static final RecoveryStore.OpenSession OTHER_RUNNING_SESSION = new RecoveryStore.OpenSession(3000, 3);

	@TempDir
	Path root;

	private Instant now = Instant.parse("2026-12-08T12:00:00Z");
	private final Set<Long> runningPids = new HashSet<>(Set.of(OTHER_RUNNING_SESSION.pid));
	private RecoveryStore recoveryStore;

	@BeforeEach
	public void createStore(){
		this.recoveryStore = this.storeFor(THIS_SESSION, new RecoveryStore.Retention(3, Duration.ofDays(30), 10_000_000));
	}

	private RecoveryStore storeFor(RecoveryStore.OpenSession session, RecoveryStore.Retention retention){
		Clock clock = new Clock() {
			@Override public ZoneOffset getZone(){ return ZoneOffset.UTC; }
			@Override public Clock withZone(ZoneId zone){ return this; }
			@Override public Instant instant(){ return RecoveryStoreTest.this.now; }
		};
		return new RecoveryStore(this.root, clock, retention, session, openSession -> this.runningPids.contains(openSession.pid));
	}

	private static String vcml(String body){
		return "<vcml><BioModel Name=\"Model A\">" + body + "</BioModel></vcml>";
	}

	private static String imageData(int byteCount, long seed){
		byte[] bytes = new byte[byteCount];
		new Random(seed).nextBytes(bytes);
		return "<ImageData X=\"8\" Y=\"8\" Z=\"1\">" + HexFormat.of().withUpperCase().formatHex(bytes) + "</ImageData>";
	}

	private void later(Duration duration){
		this.now = this.now.plus(duration);
	}

	private long filesUnder(String folder) throws IOException{
		Path path = this.root.resolve(MODEL.key()).resolve(folder);
		if (!Files.isDirectory(path)) return 0;
		try (Stream<Path> files = Files.list(path)) {
			return files.count();
		}
	}

	@Test
	public void aVersionReadsBackAsWritten() throws IOException{
		String vcml = RecoveryStoreTest.vcml("<Image>" + RecoveryStoreTest.imageData(2000, 1) + "</Image><Species Name=\"s0\"/>");
		RecoveryVersion written = this.recoveryStore.write(MODEL, vcml, RecoveryReason.AUTOSAVE, "Add Species s0");

		List<RecoveryVersion> versions = this.recoveryStore.versions(MODEL.key());
		Assertions.assertEquals(List.of(written), versions);
		Assertions.assertEquals("Add Species s0", written.label());
		Assertions.assertEquals("Model A", written.documentName());
		Assertions.assertEquals("BioModel", written.documentType());
		Assertions.assertEquals(vcml, this.recoveryStore.read(written));
	}

	@Test
	public void versionsShareTheirImages() throws IOException{
		String image = RecoveryStoreTest.imageData(5000, 2);
		this.recoveryStore.write(MODEL, RecoveryStoreTest.vcml(image + "<A/>"), RecoveryReason.AUTOSAVE, null);
		this.later(Duration.ofMinutes(5));
		RecoveryVersion second = this.recoveryStore.write(MODEL, RecoveryStoreTest.vcml(image + "<B/>"), RecoveryReason.AUTOSAVE, null);

		Assertions.assertEquals(1, this.filesUnder("images"));
		Assertions.assertTrue(this.recoveryStore.read(second).contains(image));
	}

	@Test
	public void versionsAreListedNewestFirst() throws IOException{
		this.recoveryStore.write(MODEL, RecoveryStoreTest.vcml("<A/>"), RecoveryReason.SAVED, null);
		this.later(Duration.ofMinutes(1));
		this.recoveryStore.write(MODEL, RecoveryStoreTest.vcml("<B/>"), RecoveryReason.AUTOSAVE, null);
		this.recoveryStore.write(MODEL, RecoveryStoreTest.vcml("<C/>"), RecoveryReason.CLOSED_UNSAVED, null); // same millisecond

		List<RecoveryReason> reasons = this.recoveryStore.versions(MODEL.key()).stream().map(RecoveryVersion::reason).toList();
		Assertions.assertEquals(List.of(RecoveryReason.CLOSED_UNSAVED, RecoveryReason.AUTOSAVE, RecoveryReason.SAVED), reasons);
	}

	@Test
	public void onlyTheNewestVersionsAreKept() throws IOException{
		for (int count = 0; count < 5; count++) {
			this.recoveryStore.write(MODEL, RecoveryStoreTest.vcml(RecoveryStoreTest.imageData(100, count)), RecoveryReason.AUTOSAVE, "edit " + count);
			this.later(Duration.ofMinutes(5));
		}
		List<String> labels = this.recoveryStore.versions(MODEL.key()).stream().map(RecoveryVersion::label).toList();
		Assertions.assertEquals(List.of("edit 4", "edit 3", "edit 2"), labels);
		Assertions.assertEquals(3, this.filesUnder("versions"));
		Assertions.assertEquals(3, this.filesUnder("images"), "images only dropped versions used are deleted");
	}

	@Test
	public void oldVersionsExpireButAnOpenDocumentKeepsOne() throws IOException{
		this.recoveryStore.markOpen(MODEL);
		this.recoveryStore.write(MODEL, RecoveryStoreTest.vcml("<A/>"), RecoveryReason.SAVED, null);
		this.later(Duration.ofDays(40));

		this.recoveryStore.prune();
		Assertions.assertEquals(1, this.recoveryStore.versions(MODEL.key()).size());

		this.recoveryStore.markClosed(MODEL);
		this.recoveryStore.prune();
		Assertions.assertTrue(this.recoveryStore.versions(MODEL.key()).isEmpty());
		Assertions.assertFalse(Files.exists(this.root.resolve(MODEL.key())));
	}

	@Test
	public void theLeastRecentlyWrittenDocumentsGoWhenTheStoreIsFull() throws IOException{
		RecoveryStore smallStore = this.storeFor(THIS_SESSION, new RecoveryStore.Retention(20, Duration.ofDays(30), 30_000));
		RecoveryDocument older = new RecoveryDocument("biomodel-branch-1", "BioModel", "Older", "window-1");
		RecoveryDocument newer = new RecoveryDocument("biomodel-branch-2", "BioModel", "Newer", "window-1");
		smallStore.write(older, RecoveryStoreTest.vcml(RecoveryStoreTest.imageData(12_000, 1)), RecoveryReason.SAVED, null);
		this.later(Duration.ofMinutes(1));
		smallStore.write(newer, RecoveryStoreTest.vcml(RecoveryStoreTest.imageData(12_000, 2)), RecoveryReason.SAVED, null);
		this.later(Duration.ofMinutes(1));
		smallStore.write(newer, RecoveryStoreTest.vcml(RecoveryStoreTest.imageData(12_000, 3)), RecoveryReason.SAVED, null);

		Assertions.assertTrue(smallStore.versions(older.key()).isEmpty());
		Assertions.assertEquals(2, smallStore.versions(newer.key()).size());
	}

	@Test
	public void unsavedWorkOfACrashedVCellIsOffered() throws IOException{
		RecoveryStore crashedStore = this.storeFor(CRASHED_SESSION, RecoveryStore.Retention.DEFAULT);
		crashedStore.markOpen(MODEL);
		crashedStore.write(MODEL, RecoveryStoreTest.vcml("<A/>"), RecoveryReason.SAVED, null);
		this.later(Duration.ofMinutes(5));
		crashedStore.write(MODEL, RecoveryStoreTest.vcml("<B/>"), RecoveryReason.AUTOSAVE, "Add Species s0");

		List<RecoveryVersion> unclosed = this.recoveryStore.unclosedWork();
		Assertions.assertEquals(1, unclosed.size());
		Assertions.assertEquals("Add Species s0", unclosed.get(0).label());
		Assertions.assertEquals(RecoveryStoreTest.vcml("<B/>"), this.recoveryStore.read(unclosed.get(0)));

		this.recoveryStore.prune();
		Assertions.assertEquals(unclosed, this.recoveryStore.unclosedWork(), "offered until opened or discarded");
		this.recoveryStore.stopOffering(unclosed.get(0));
		Assertions.assertTrue(this.recoveryStore.unclosedWork().isEmpty(), "discarded");
		Assertions.assertEquals(2, this.recoveryStore.versions(MODEL.key()).size(), "still in the version history");
	}

	@Test
	public void nothingIsOfferedForCleanClosesSavesOrRunningVCells() throws IOException{
		RecoveryStore crashedStore = this.storeFor(CRASHED_SESSION, RecoveryStore.Retention.DEFAULT);
		RecoveryDocument savedLast = new RecoveryDocument("biomodel-branch-7", "BioModel", "Saved last", "window-1");
		crashedStore.markOpen(savedLast);
		crashedStore.write(savedLast, RecoveryStoreTest.vcml("<A/>"), RecoveryReason.SAVED, null);

		RecoveryDocument closedCleanly = new RecoveryDocument("biomodel-branch-8", "BioModel", "Closed", "window-1");
		crashedStore.markOpen(closedCleanly);
		crashedStore.write(closedCleanly, RecoveryStoreTest.vcml("<A/>"), RecoveryReason.AUTOSAVE, null);
		crashedStore.markClosed(closedCleanly);

		RecoveryStore runningStore = this.storeFor(OTHER_RUNNING_SESSION, RecoveryStore.Retention.DEFAULT);
		RecoveryDocument openElsewhere = new RecoveryDocument("biomodel-branch-9", "BioModel", "Open elsewhere", "window-1");
		runningStore.markOpen(openElsewhere);
		runningStore.write(openElsewhere, RecoveryStoreTest.vcml("<A/>"), RecoveryReason.AUTOSAVE, null);

		Assertions.assertTrue(this.recoveryStore.unclosedWork().isEmpty());
		this.recoveryStore.prune();
		Assertions.assertTrue(runningStore.unclosedWork().isEmpty(), "its own documents are open, not unclosed");
	}

	/** A window that opens recovered work takes over the crashed window's id: opened, it is offered no more; after a second crash it is. */
	@Test
	public void recoveredWorkIsOfferedAgainOnlyAfterAnotherCrash() throws IOException{
		RecoveryStore crashedStore = this.storeFor(CRASHED_SESSION, RecoveryStore.Retention.DEFAULT);
		crashedStore.markOpen(MODEL);
		RecoveryVersion autosaved = crashedStore.write(MODEL, RecoveryStoreTest.vcml("<A/>"), RecoveryReason.AUTOSAVE, null);

		RecoveryStore.OpenSession nextSession = new RecoveryStore.OpenSession(4000, 4);
		this.runningPids.add(nextSession.pid);
		RecoveryStore nextStore = this.storeFor(nextSession, RecoveryStore.Retention.DEFAULT);
		nextStore.markOpen(MODEL);
		Assertions.assertTrue(this.recoveryStore.unclosedWork().isEmpty(), "open again");

		this.runningPids.remove(nextSession.pid);
		Assertions.assertEquals(List.of(autosaved), this.recoveryStore.unclosedWork(), "never saved since");

		this.later(Duration.ofMinutes(1));
		nextStore.write(MODEL, RecoveryStoreTest.vcml("<A/>"), RecoveryReason.SAVED, null);
		Assertions.assertTrue(this.recoveryStore.unclosedWork().isEmpty(), "saved");
	}

	/** Two versions of one model open at once: closing or saving one window says nothing about the other's edits. */
	@Test
	public void eachWindowOfADocumentCountsForItself() throws IOException{
		RecoveryDocument otherWindow = new RecoveryDocument(MODEL.key(), "BioModel", "Model A", "window-2");
		RecoveryStore crashedStore = this.storeFor(CRASHED_SESSION, RecoveryStore.Retention.DEFAULT);
		crashedStore.markOpen(MODEL);
		crashedStore.markOpen(otherWindow);
		crashedStore.write(MODEL, RecoveryStoreTest.vcml("<Edited/>"), RecoveryReason.AUTOSAVE, "Add Species s0");
		this.later(Duration.ofMinutes(1));
		crashedStore.write(otherWindow, RecoveryStoreTest.vcml("<Other/>"), RecoveryReason.SAVED, null);
		crashedStore.markClosed(otherWindow);

		List<RecoveryVersion> unclosed = this.recoveryStore.unclosedWork();
		Assertions.assertEquals(List.of("Add Species s0"), unclosed.stream().map(RecoveryVersion::label).toList());

		// opening and closing the model before answering the offer leaves the offer
		RecoveryDocument openedMeanwhile = new RecoveryDocument(MODEL.key(), "BioModel", "Model A", "window-3");
		this.recoveryStore.markOpen(openedMeanwhile);
		this.recoveryStore.markClosed(openedMeanwhile);
		Assertions.assertEquals(unclosed, this.recoveryStore.unclosedWork());
	}

	/** A step that fell off the undo history is written late, but is older work than the last autosave. */
	@Test
	public void theLastAutosaveIsOfferedRatherThanADroppedUndoStep() throws IOException{
		RecoveryStore crashedStore = this.storeFor(CRASHED_SESSION, RecoveryStore.Retention.DEFAULT);
		crashedStore.markOpen(MODEL);
		crashedStore.write(MODEL, RecoveryStoreTest.vcml("<Newest/>"), RecoveryReason.AUTOSAVE, "newest edit");
		this.later(Duration.ofMinutes(6));
		crashedStore.write(MODEL, RecoveryStoreTest.vcml("<Oldest/>"), RecoveryReason.UNDO_OVERFLOW, "oldest step");

		Assertions.assertEquals("newest edit", this.recoveryStore.unclosedWork().get(0).label());
	}

	@Test
	public void workStillOfferedIsNotPruned() throws IOException{
		RecoveryStore crashedStore = this.storeFor(CRASHED_SESSION, RecoveryStore.Retention.DEFAULT);
		crashedStore.markOpen(MODEL);
		RecoveryVersion unsaved = crashedStore.write(MODEL, RecoveryStoreTest.vcml("<A/>"), RecoveryReason.AUTOSAVE, null);
		this.later(Duration.ofDays(40));

		this.recoveryStore.prune();
		Assertions.assertEquals(List.of(unsaved), this.recoveryStore.unclosedWork());
		this.recoveryStore.stopOffering(unsaved);
		this.recoveryStore.prune();
		Assertions.assertFalse(Files.exists(this.root.resolve(MODEL.key())));
	}

	/** A window that crashed before keeping anything leaves nothing behind. */
	@Test
	public void aCrashedWindowWithNoVersionsIsForgotten(){
		this.storeFor(CRASHED_SESSION, RecoveryStore.Retention.DEFAULT).markOpen(MODEL);
		this.recoveryStore.prune();
		Assertions.assertFalse(Files.exists(this.root.resolve(MODEL.key())));
	}

	/** A damaged index is put aside, not overwritten, and does not stop new versions from being kept. */
	@Test
	public void aDamagedIndexIsPutAside() throws IOException{
		this.recoveryStore.write(MODEL, RecoveryStoreTest.vcml("<A/>"), RecoveryReason.SAVED, null);
		Path indexFile = this.root.resolve(MODEL.key()).resolve("index.json");
		Files.writeString(indexFile, "{\"versions\": [");
		Assertions.assertTrue(this.recoveryStore.versions(MODEL.key()).isEmpty());
		Assertions.assertTrue(this.recoveryStore.unclosedWork().isEmpty());

		this.recoveryStore.write(MODEL, RecoveryStoreTest.vcml("<B/>"), RecoveryReason.SAVED, null);
		Assertions.assertEquals(1, this.recoveryStore.versions(MODEL.key()).size());
		Assertions.assertTrue(Files.exists(indexFile.resolveSibling("index.json.damaged")));
	}

	@Test
	public void writesAskedForBeforeExitFinish(){
		this.recoveryStore.markOpen(MODEL);
		for (int count = 0; count < 3; count++) {
			this.recoveryStore.writeLater(MODEL, RecoveryStoreTest.vcml("<E" + count + "/>"), RecoveryReason.CLOSED_UNSAVED, null);
		}
		this.recoveryStore.afterWrites(() -> this.recoveryStore.markClosed(MODEL));
		this.recoveryStore.finishWrites(10);

		Assertions.assertEquals(3, this.recoveryStore.versions(MODEL.key()).size());
		Assertions.assertTrue(this.recoveryStore.unclosedWork().isEmpty());
	}

	@Test
	public void documentKeysCannotLeaveTheStore(){
		RecoveryDocument escaping = new RecoveryDocument("../outside", "BioModel", "x", "window-1");
		Assertions.assertThrows(IllegalArgumentException.class,
				() -> this.recoveryStore.write(escaping, RecoveryStoreTest.vcml("<A/>"), RecoveryReason.SAVED, null));
	}

	@Test
	public void keysFollowTheVersionBranchOnceSaved(){
		Assertions.assertEquals("biomodel-branch-123", RecoveryDocument.of("BioModel", "m", "123", "abc").key());
		Assertions.assertEquals("mathmodel-new-abc", RecoveryDocument.of("MathModel", "m", null, "abc").key());
	}
}

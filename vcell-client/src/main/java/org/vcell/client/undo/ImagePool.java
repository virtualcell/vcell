package org.vcell.client.undo;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps each image of a document's history once. A snapshot's <code>&lt;ImageData&gt;</code> payloads (the image pixels,
 * already compressed and hex-encoded) are lifted out and replaced by a short reference to an entry here, so a history of
 * many steps over a document with large images stores each distinct image once, not once per step and per application.
 * <br/>
 * Entries are counted by reference: each snapshot that lifts an image holds one reference to it until it is released.
 */
final class ImagePool {
	private static final Pattern IMAGE_DATA = Pattern.compile("(<ImageData\\b[^>]*>)([^<]*)(</ImageData>)");
	private static final String REFERENCE_PREFIX = "@pool:";
	private static final HexFormat UPPER_CASE_HEX = HexFormat.of().withUpperCase(); // as org.vcell.util.Hex writes pixels

	private final Map<String, Entry> entries = new HashMap<>();
	private long byteSize = 0;

	/** A snapshot with its images lifted out: the rest of the text, and the image entries it now refers to. */
	record Lifted(String residual, List<String> imageHashes) {}

	private static final class Entry {
		private final byte[] storedBytes;
		private final boolean storedAsBinary; // true: hex payload decoded to bytes; false: payload text kept as is
		private int referenceCount = 0;

		private Entry(byte[] storedBytes, boolean storedAsBinary){
			this.storedBytes = storedBytes;
			this.storedAsBinary = storedAsBinary;
		}

		private String payload(){
			if (this.storedAsBinary) return ImagePool.UPPER_CASE_HEX.formatHex(this.storedBytes);
			return new String(this.storedBytes, StandardCharsets.ISO_8859_1);
		}
	}

	/**
	 * Lifts the image payloads out of a snapshot, adding one reference to each image it holds.
	 * @param vcml the snapshot's text
	 * @return the text with each payload replaced by a reference, and the images it refers to (one per payload)
	 */
	Lifted lift(String vcml){
		Matcher matcher = ImagePool.IMAGE_DATA.matcher(vcml);
		StringBuilder residual = new StringBuilder(vcml.length());
		List<String> imageHashes = new ArrayList<>();
		while (matcher.find()) {
			String imageHash = this.addReference(matcher.group(2));
			imageHashes.add(imageHash);
			String reference = matcher.group(1) + ImagePool.REFERENCE_PREFIX + imageHash + matcher.group(3);
			matcher.appendReplacement(residual, Matcher.quoteReplacement(reference));
		}
		matcher.appendTail(residual);
		return new Lifted(residual.toString(), List.copyOf(imageHashes));
	}

	/**
	 * Puts the image payloads back into a lifted snapshot.
	 * @param residual a snapshot's text as <code>lift</code> returned it
	 * @return the snapshot's original text
	 */
	String restore(String residual){
		Matcher matcher = ImagePool.IMAGE_DATA.matcher(residual);
		StringBuilder vcml = new StringBuilder(residual.length());
		while (matcher.find()) {
			String content = matcher.group(2);
			String payload = content;
			if (content.startsWith(ImagePool.REFERENCE_PREFIX)) {
				Entry entry = this.entries.get(content.substring(ImagePool.REFERENCE_PREFIX.length()));
				if (null == entry) throw new IllegalStateException("history image " + content + " was released");
				payload = entry.payload();
			}
			matcher.appendReplacement(vcml, Matcher.quoteReplacement(matcher.group(1) + payload + matcher.group(3)));
		}
		matcher.appendTail(vcml);
		return vcml.toString();
	}

	/** Drops one reference to each image; an image no snapshot refers to any more is freed. */
	void release(List<String> imageHashes){
		for (String imageHash : imageHashes) {
			Entry entry = this.entries.get(imageHash);
			if (null == entry) continue;
			entry.referenceCount--;
			if (entry.referenceCount > 0) continue;
			this.entries.remove(imageHash);
			this.byteSize -= entry.storedBytes.length;
		}
	}

	/** @return the bytes the pool holds */
	long byteSize(){
		return this.byteSize;
	}

	/** @return how many distinct images the pool holds */
	int imageCount(){
		return this.entries.size();
	}

	void clear(){
		this.entries.clear();
		this.byteSize = 0;
	}

	private String addReference(String payload){
		String imageHash = ImagePool.hashOf(payload);
		Entry entry = this.entries.get(imageHash);
		if (null == entry) {
			entry = ImagePool.entryFor(payload);
			this.entries.put(imageHash, entry);
			this.byteSize += entry.storedBytes.length;
		}
		entry.referenceCount++;
		return imageHash;
	}

	// stores a hex payload as its bytes (half the size) when it reads back exactly; anything else as its text
	private static Entry entryFor(String payload){
		try {
			byte[] decoded = ImagePool.UPPER_CASE_HEX.parseHex(payload);
			if (payload.equals(ImagePool.UPPER_CASE_HEX.formatHex(decoded))) return new Entry(decoded, true);
		} catch (IllegalArgumentException notPlainHex) {
			// falls through: kept as text
		}
		return new Entry(payload.getBytes(StandardCharsets.ISO_8859_1), false);
	}

	private static String hashOf(String payload){
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.ISO_8859_1));
			return HexFormat.of().formatHex(digest);
		} catch (NoSuchAlgorithmException noSha256) {
			throw new IllegalStateException(noSha256); // every Java platform has SHA-256
		}
	}
}

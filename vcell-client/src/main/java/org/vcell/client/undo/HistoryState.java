package org.vcell.client.undo;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * One step of a document's history: the document as it was after an edit, kept as gzipped VCML with its images lifted
 * into the history's <code>ImagePool</code>, plus the state VCML does not hold.
 */
final class HistoryState {
	private final byte[] compressedResidual;
	private final List<String> imageHashes;
	private final SidecarState sidecarState;
	private final String label; // what the edit that led here was, for "Undo <label>"; null when not known

	private HistoryState(byte[] compressedResidual, List<String> imageHashes, SidecarState sidecarState, String label){
		this.compressedResidual = compressedResidual;
		this.imageHashes = imageHashes;
		this.sidecarState = sidecarState;
		this.label = label;
	}

	/**
	 * Makes a step from a document's VCML, adding references to its images in the pool.
	 * @param vcml         the document as VCML
	 * @param sidecarState what VCML does not hold
	 * @param label        the edit that led here, or null
	 * @param imagePool    the history's image pool
	 * @return the step
	 */
	static HistoryState capture(String vcml, SidecarState sidecarState, String label, ImagePool imagePool){
		ImagePool.Lifted lifted = imagePool.lift(vcml);
		byte[] compressed = HistoryState.gzip(lifted.residual().getBytes(StandardCharsets.UTF_8));
		return new HistoryState(compressed, lifted.imageHashes(), sidecarState, label);
	}

	/** @return the document's VCML as it was at this step */
	String vcml(ImagePool imagePool){
		String residual = new String(HistoryState.gunzip(this.compressedResidual), StandardCharsets.UTF_8);
		return imagePool.restore(residual);
	}

	/** Gives back this step's references to its images. */
	void releaseImages(ImagePool imagePool){
		imagePool.release(this.imageHashes);
	}

	SidecarState sidecarState(){
		return this.sidecarState;
	}

	String label(){
		return this.label;
	}

	/** @return the bytes this step holds, not counting its images (the pool counts those) */
	long byteSize(){
		return this.compressedResidual.length;
	}

	private static byte[] gzip(byte[] uncompressed){
		ByteArrayOutputStream compressed = new ByteArrayOutputStream(Math.max(64, uncompressed.length / 8));
		try (GZIPOutputStream gzipStream = new GZIPOutputStream(compressed)) {
			gzipStream.write(uncompressed);
		} catch (IOException inMemory) {
			throw new UncheckedIOException(inMemory);
		}
		return compressed.toByteArray();
	}

	private static byte[] gunzip(byte[] compressed){
		try (GZIPInputStream gzipStream = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
			return gzipStream.readAllBytes();
		} catch (IOException inMemory) {
			throw new UncheckedIOException(inMemory);
		}
	}
}

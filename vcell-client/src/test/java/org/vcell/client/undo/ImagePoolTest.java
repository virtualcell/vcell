package org.vcell.client.undo;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.List;
import java.util.Random;

@Tag("Fast")
public class ImagePoolTest {

	private static String imageData(String payload){
		return "<ImageData X=\"8\" Y=\"8\" Z=\"1\" CompressedSize=\"" + payload.length() / 2 + "\">" + payload + "</ImageData>";
	}

	private static String randomHex(int byteCount, long seed){
		byte[] bytes = new byte[byteCount];
		new Random(seed).nextBytes(bytes);
		return HexFormat.of().withUpperCase().formatHex(bytes);
	}

	@Test
	public void liftAndRestoreGiveBackTheSameText(){
		ImagePool imagePool = new ImagePool();
		String vcml = "<BioModel><Image>" + ImagePoolTest.imageData(ImagePoolTest.randomHex(1000, 1)) + "</Image>"
				+ "<Image>" + ImagePoolTest.imageData(ImagePoolTest.randomHex(500, 2)) + "</Image></BioModel>";
		ImagePool.Lifted lifted = imagePool.lift(vcml);

		Assertions.assertTrue(lifted.residual().length() < 400, "the payloads are out of the text");
		Assertions.assertEquals(2, lifted.imageHashes().size());
		Assertions.assertEquals(vcml, imagePool.restore(lifted.residual()));
	}

	@Test
	public void sameImageIsStoredOnceAsBytes(){
		ImagePool imagePool = new ImagePool();
		String image = ImagePoolTest.imageData(ImagePoolTest.randomHex(1000, 3));
		imagePool.lift("<a>" + image + image + "</a>");
		imagePool.lift("<b>" + image + "</b>");

		Assertions.assertEquals(1, imagePool.imageCount());
		Assertions.assertEquals(1000, imagePool.byteSize(), "hex is stored decoded, at half its length");
	}

	@Test
	public void imageIsFreedWhenNoSnapshotRefersToIt(){
		ImagePool imagePool = new ImagePool();
		String image = ImagePoolTest.imageData(ImagePoolTest.randomHex(100, 4));
		ImagePool.Lifted first = imagePool.lift("<a>" + image + "</a>");
		ImagePool.Lifted second = imagePool.lift("<b>" + image + "</b>");

		imagePool.release(first.imageHashes());
		Assertions.assertEquals(1, imagePool.imageCount());
		Assertions.assertEquals("<b>" + image + "</b>", imagePool.restore(second.residual()));
		imagePool.release(second.imageHashes());
		Assertions.assertEquals(0, imagePool.imageCount());
		Assertions.assertEquals(0, imagePool.byteSize());
	}

	@Test
	public void payloadThatIsNotUpperCaseHexIsKeptAsText(){
		ImagePool imagePool = new ImagePool();
		String vcml = "<a>" + ImagePoolTest.imageData("0a1b2c") + ImagePoolTest.imageData("odd text") + "</a>";
		ImagePool.Lifted lifted = imagePool.lift(vcml);
		Assertions.assertEquals(vcml, imagePool.restore(lifted.residual()));
		Assertions.assertEquals(List.of(), imagePool.lift("<no images/>").imageHashes());
	}

	@Test
	public void restoringAReleasedImageFailsLoudly(){
		ImagePool imagePool = new ImagePool();
		ImagePool.Lifted lifted = imagePool.lift("<a>" + ImagePoolTest.imageData("0A0B") + "</a>");
		imagePool.release(lifted.imageHashes());
		Assertions.assertThrows(IllegalStateException.class, () -> imagePool.restore(lifted.residual()));
	}
}

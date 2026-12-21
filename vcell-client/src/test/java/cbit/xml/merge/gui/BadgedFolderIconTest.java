package cbit.xml.merge.gui;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

@Tag("Fast")
public class BadgedFolderIconTest {

	@Test
	public void badgeSitsInTheLowerRightInItsColor(){
		for (BadgedFolderIcon.Badge badge : new BadgedFolderIcon.Badge[]{ BadgedFolderIcon.Badge.MODIFIED_INSIDE,
				BadgedFolderIcon.Badge.NEW, BadgedFolderIcon.Badge.REMOVED, BadgedFolderIcon.Badge.ALTERED }) {
			BufferedImage image = BadgedFolderIconTest.paint(new BadgedFolderIcon(badge, false, Color.white));
			Assertions.assertTrue(BadgedFolderIconTest.cornerHas(image, badge.color()), badge + " has no badge in the corner");
		}
	}

	@Test
	public void noBadgeLeavesTheFolderAlone(){
		BadgedFolderIcon plain = new BadgedFolderIcon(BadgedFolderIcon.Badge.NONE, true, Color.white);
		BufferedImage image = BadgedFolderIconTest.paint(plain);
		for (BadgedFolderIcon.Badge badge : BadgedFolderIcon.Badge.values()) {
			if (BadgedFolderIcon.Badge.NONE == badge) continue;
			Assertions.assertFalse(BadgedFolderIconTest.cornerHas(image, badge.color()), "a " + badge + " badge");
		}
	}

	private static BufferedImage paint(BadgedFolderIcon icon){
		BufferedImage image = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = image.createGraphics();
		icon.paintIcon(null, graphics, 0, 0);
		graphics.dispose();
		return image;
	}

	// whether the badge's corner, its lower right 9 pixels square, shows the color
	private static boolean cornerHas(BufferedImage image, Color color){
		for (int x = image.getWidth() - 9; x < image.getWidth(); x++) {
			for (int y = image.getHeight() - 9; y < image.getHeight(); y++) {
				Color pixel = new Color(image.getRGB(x, y), true);
				if (200 < pixel.getAlpha() && BadgedFolderIconTest.isNear(color, pixel)) return true;
			}
		}
		return false;
	}

	private static boolean isNear(Color expected, Color actual){
		return 40 > Math.abs(expected.getRed() - actual.getRed()) + Math.abs(expected.getGreen() - actual.getGreen())
				+ Math.abs(expected.getBlue() - actual.getBlue());
	}
}

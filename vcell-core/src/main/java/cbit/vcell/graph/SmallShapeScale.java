package cbit.vcell.graph;

import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.function.DoubleSupplier;

/**
 * How much larger than drawn the small rule-based shapes (the depictions in tables, lists and trees) are painted, so
 * they grow and shrink with the text beside them. Their sizes and positions are written in pixels at the text size
 * they were designed for; the desktop client supplies the ratio of the current text size to that one. Without a
 * client (tests, the server) they paint at 1.
 */
public final class SmallShapeScale {
	private static DoubleSupplier scale = () -> 1.0;

	private SmallShapeScale() {
	}

	/** Sets where the scale comes from: read at every paint, so a change of text size shows at the next repaint. */
	public static void setScale(DoubleSupplier scale) {
		SmallShapeScale.scale = null == scale ? () -> 1.0 : scale;
	}

	public static double get() {
		double value = SmallShapeScale.scale.getAsDouble();
		return value > 0 ? value : 1.0;
	}

	/** A copy of the graphics scaled by {@link #get()}, to paint a shape's design coordinates on; dispose of it after. */
	static Graphics2D scaled(Graphics g) {
		Graphics2D scaled = (Graphics2D) g.create();
		double factor = SmallShapeScale.get();
		if (1.0 != factor) scaled.scale(factor, factor);
		return scaled;
	}

	/**
	 * As {@link #scaled(Graphics)}, also moved down so a band <code>designTop</code> above and below a shape
	 * <code>designHeight</code> tall sits in the middle of a row <code>rowHeight</code> pixels tall. Shapes in one row
	 * share their top and height, so they move together and stay lined up.
	 */
	static Graphics2D centered(Graphics g, int designTop, int designHeight, int rowHeight) {
		double factor = SmallShapeScale.get();
		Graphics2D centered = (Graphics2D) g.create();
		int band = (int) Math.ceil((2 * designTop + designHeight) * factor);
		int shift = Math.max(0, (rowHeight - band) / 2);
		if (0 != shift) centered.translate(0, shift);
		if (1.0 != factor) centered.scale(factor, factor);
		return centered;
	}

	/** A design length at the current scale, rounded up so nothing painted is clipped. */
	static int scaled(int length) {
		return (int) Math.ceil(length * SmallShapeScale.get());
	}
}

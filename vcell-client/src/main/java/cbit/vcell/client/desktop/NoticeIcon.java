package cbit.vcell.client.desktop;

import javax.swing.Icon;
import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;

/**
 * A notice's level as a sign: a blue circle with an "i" for a notification, an amber triangle with an "!" for a
 * warning, a red octagon with an "!" for an alert. It can be faded, for the footer's flashing.
 */
public final class NoticeIcon implements Icon {
	private static final Color BLUE = new Color(0x2F80ED), AMBER = new Color(0xF2A900), RED = new Color(0xD32F2F);
	private final Notice.Level level;
	private final int size;
	private float alpha = 1f;

	public NoticeIcon(Notice.Level level, int size) {
		this.level = level;
		this.size = size;
	}

	public Notice.Level getLevel() {
		return this.level;
	}

	/** How opaque it is drawn, from 0 to 1. */
	public void setAlpha(float alpha) {
		this.alpha = Math.max(0f, Math.min(1f, alpha));
	}

	@Override
	public void paintIcon(Component c, Graphics g, int x, int y) {
		Graphics2D g2 = (Graphics2D) g.create();
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, this.alpha));
		float side = this.size, inset = side * 0.06f;
		Shape sign = switch (this.level) {
			case NOTIFICATION -> new Ellipse2D.Float(x + inset, y + inset, side - 2 * inset, side - 2 * inset);
			case WARNING -> NoticeIcon.triangle(x, y, side, inset);
			case ALERT -> NoticeIcon.octagon(x, y, side, inset);
		};
		g2.setColor(switch (this.level) {
			case NOTIFICATION -> BLUE;
			case WARNING -> AMBER;
			case ALERT -> RED;
		});
		g2.fill(sign);
		g2.setStroke(new BasicStroke(side / 14f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g2.draw(sign); // rounds its corners
		g2.setColor(Notice.Level.WARNING == this.level ? Color.BLACK : Color.WHITE);
		g2.setStroke(new BasicStroke(side / 9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		float middle = x + side / 2f, dot = side / 8f;
		if (Notice.Level.NOTIFICATION == this.level) { // "i": the dot above, the stroke below
			g2.fill(new Ellipse2D.Float(middle - dot / 2f, y + side * 0.22f, dot, dot));
			g2.draw(new Line2D.Float(middle, y + side * 0.45f, middle, y + side * 0.74f));
		} else { // "!": the stroke above, the dot below; a triangle's sits lower
			float top = Notice.Level.WARNING == this.level ? 0.38f : 0.26f, bottom = Notice.Level.WARNING == this.level ? 0.66f : 0.58f;
			g2.draw(new Line2D.Float(middle, y + side * top, middle, y + side * bottom));
			g2.fill(new Ellipse2D.Float(middle - dot / 2f, y + side * (bottom + 0.1f), dot, dot));
		}
		g2.dispose();
	}

	private static Shape triangle(int x, int y, float side, float inset) {
		Path2D.Float triangle = new Path2D.Float();
		triangle.moveTo(x + side / 2f, y + inset);
		triangle.lineTo(x + side - inset, y + side - inset);
		triangle.lineTo(x + inset, y + side - inset);
		triangle.closePath();
		return triangle;
	}

	private static Shape octagon(int x, int y, float side, float inset) {
		Path2D.Float octagon = new Path2D.Float();
		double radius = (side - 2 * inset) / 2.0, centerX = x + side / 2.0, centerY = y + side / 2.0;
		for (int corner = 0; corner < 8; corner++) {
			double angle = Math.PI / 8 + corner * Math.PI / 4; // flat top and sides, as a stop sign
			double pointX = centerX + radius * Math.cos(angle), pointY = centerY + radius * Math.sin(angle);
			if (0 == corner) octagon.moveTo(pointX, pointY);
			else octagon.lineTo(pointX, pointY);
		}
		octagon.closePath();
		return octagon;
	}

	@Override
	public int getIconWidth() {
		return this.size;
	}

	@Override
	public int getIconHeight() {
		return this.size;
	}
}

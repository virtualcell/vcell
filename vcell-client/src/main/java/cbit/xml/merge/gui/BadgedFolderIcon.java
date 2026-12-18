package cbit.xml.merge.gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;

import javax.swing.Icon;
import javax.swing.UIManager;

import com.formdev.flatlaf.icons.FlatTreeClosedIcon;
import com.formdev.flatlaf.icons.FlatTreeOpenIcon;

import cbit.vcell.client.laf.VCellColors;

/**
 * FlatLaf's tree folder, closed or open, with a round badge in its lower right saying how the item differs between
 * the two models. Drawn, not an image, so it is sharp at any scale and follows a change of theme. It is FlatLaf's
 * folder in every theme, Aqua's and Nimbus's included, so the compare tree, its key and its help all look the same.
 */
final class BadgedFolderIcon implements Icon {

	/** How an item differs, and the badge that says so. */
	enum Badge {
		NONE(null),
		MODIFIED_INSIDE(new Color(0xD4A000)),
		NEW(new Color(0x3D8BFF)),
		REMOVED(new Color(0xE5484D)),
		ALTERED(new Color(0xE08A2C));

		private final Color color;

		Badge(Color color){
			this.color = color;
		}

		/** The badge's color; null for no badge. */
		Color color(){
			return this.color;
		}
	}

	private static final double BADGE_SIZE = 9;
	// the gap around the badge, in the color behind the icon, that parts it from the folder
	private static final double RING = 1.2;

	private final Badge badge;
	private final boolean open;
	private final Color behind;

	/** @param behind the color behind the icon, as its row shows it (selected or not); null for its component's */
	BadgedFolderIcon(Badge badge, boolean open, Color behind){
		this.badge = badge;
		this.open = open;
		this.behind = behind;
	}

	// made each time, as it takes its color from the theme as it is made
	private Icon folder(){
		return this.open ? new FlatTreeOpenIcon() : new FlatTreeClosedIcon();
	}

	@Override
	public void paintIcon(Component component, Graphics graphics, int x, int y){
		Graphics2D folderGraphics = (Graphics2D) graphics.create();
		try {
			// a FlatLaf theme gives the folder its own color; any other draws it in this one
			Color folderColor = UIManager.getColor("Tree.icon.closedColor");
			folderGraphics.setColor(null != folderColor ? folderColor : VCellColors.getDimForeground());
			this.folder().paintIcon(component, folderGraphics, x, y);
		} finally {
			folderGraphics.dispose();
		}
		if (Badge.NONE == this.badge) return;
		Graphics2D g = (Graphics2D) graphics.create();
		try {
			g.translate(x, y);
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			double left = this.getIconWidth() - BADGE_SIZE;
			double top = this.getIconHeight() - BADGE_SIZE;
			Color ring = null != this.behind ? this.behind : BadgedFolderIcon.backgroundOf(component);
			if (null != ring) {
				g.setColor(ring);
				g.fill(new Ellipse2D.Double(left - RING, top - RING, BADGE_SIZE + 2 * RING, BADGE_SIZE + 2 * RING));
			}
			g.setColor(this.badge.color);
			g.fill(new Ellipse2D.Double(left, top, BADGE_SIZE, BADGE_SIZE));
			g.setColor(Color.white);
			BadgedFolderIcon.paintMark(g, this.badge, left + BADGE_SIZE / 2, top + BADGE_SIZE / 2);
		} finally {
			g.dispose();
		}
	}

	// the background of the first opaque component the icon is painted on
	private static Color backgroundOf(Component component){
		for (Component shown = component; null != shown; shown = shown.getParent()) {
			if (shown.isOpaque()) return shown.getBackground();
		}
		return null;
	}

	private static void paintMark(Graphics2D g, Badge badge, double centerX, double centerY){
		g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		double arm = BADGE_SIZE * 0.25;
		switch (badge) {
			case MODIFIED_INSIDE -> {
				double dot = BADGE_SIZE * 0.36;
				g.fill(new Ellipse2D.Double(centerX - dot / 2, centerY - dot / 2, dot, dot));
			}
			case NEW -> {
				g.draw(new Line2D.Double(centerX - arm, centerY, centerX + arm, centerY));
				g.draw(new Line2D.Double(centerX, centerY - arm, centerX, centerY + arm));
			}
			case REMOVED -> {
				double diagonal = BADGE_SIZE * 0.2;
				g.draw(new Line2D.Double(centerX - diagonal, centerY - diagonal, centerX + diagonal, centerY + diagonal));
				g.draw(new Line2D.Double(centerX - diagonal, centerY + diagonal, centerX + diagonal, centerY - diagonal));
			}
			case ALTERED -> {
				g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 8));
				FontMetrics metrics = g.getFontMetrics();
				float textX = (float) (centerX - metrics.stringWidth("?") / 2.0);
				float textY = (float) (centerY + (metrics.getAscent() - metrics.getDescent()) / 2.0);
				g.drawString("?", textX, textY);
			}
			default -> { }
		}
	}

	@Override
	public int getIconWidth(){
		return this.folder().getIconWidth();
	}

	@Override
	public int getIconHeight(){
		return this.folder().getIconHeight();
	}
}

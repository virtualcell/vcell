package org.vcell.util.gui;

import java.awt.BasicStroke;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

import javax.swing.Icon;
import javax.swing.UIManager;

/** A trash can, drawn in its button's text color (dimmed while the button is disabled), for Delete in a tool bar. */
public final class TrashIcon implements Icon {
	private static final int SIZE = 16;

	@Override
	public void paintIcon(Component component, Graphics graphics, int x, int y) {
		Graphics2D g = (Graphics2D) graphics.create();
		try {
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setColor(null == component || component.isEnabled() ? (null == component ? UIManager.getColor("Label.foreground") : component.getForeground())
					: UIManager.getColor("Label.disabledForeground"));
			g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.translate(x, y);
			g.drawLine(2, 4, 14, 4); // the lid
			g.drawLine(6, 4, 6, 2); // its handle
			g.drawLine(6, 2, 10, 2);
			g.drawLine(10, 2, 10, 4);
			g.drawLine(4, 4, 5, 14); // the can, narrowing to its base
			g.drawLine(5, 14, 11, 14);
			g.drawLine(11, 14, 12, 4);
			g.drawLine(7, 7, 7, 12); // its ribs
			g.drawLine(9, 7, 9, 12);
		} finally {
			g.dispose();
		}
	}

	@Override
	public int getIconWidth() {
		return SIZE;
	}

	@Override
	public int getIconHeight() {
		return SIZE;
	}
}

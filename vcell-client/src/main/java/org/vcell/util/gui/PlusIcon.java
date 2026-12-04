package org.vcell.util.gui;

import java.awt.BasicStroke;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

import javax.swing.Icon;
import javax.swing.UIManager;

/** A plus, drawn in its button's text color (dimmed while the button is disabled), for New in a tool bar. */
public final class PlusIcon implements Icon {
	private static final int SIZE = 16;

	@Override
	public void paintIcon(Component component, Graphics graphics, int x, int y) {
		Graphics2D painter = (Graphics2D) graphics.create();
		try {
			painter.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			painter.setColor(PlusIcon.inkFor(component));
			painter.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			painter.translate(x, y);
			painter.drawLine(8, 3, 8, 13);
			painter.drawLine(3, 8, 13, 8);
		} finally {
			painter.dispose();
		}
	}

	// the button's text color, or the disabled one
	static java.awt.Color inkFor(Component component) {
		if (null == component) return UIManager.getColor("Label.foreground");
		return component.isEnabled() ? component.getForeground() : UIManager.getColor("Label.disabledForeground");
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

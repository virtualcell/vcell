package org.vcell.util.gui;

import java.awt.BasicStroke;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

import javax.swing.Icon;

/** Two overlapping sheets, the front one with a plus, in its button's text color: Duplicate in a tool bar. */
public final class DuplicateIcon implements Icon {
	private static final int SIZE = 16;

	@Override
	public void paintIcon(Component component, Graphics graphics, int x, int y) {
		Graphics2D painter = (Graphics2D) graphics.create();
		try {
			painter.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			painter.setColor(PlusIcon.inkFor(component));
			painter.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			painter.translate(x, y);
			painter.drawLine(2, 10, 2, 2); // the sheet behind: its left and top edges, the rest hidden
			painter.drawLine(2, 2, 10, 2);
			painter.drawRoundRect(5, 5, 9, 9, 2, 2); // the sheet in front
			painter.drawLine(9, 7, 9, 12); // its plus
			painter.drawLine(7, 9, 12, 9);
		} finally {
			painter.dispose();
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

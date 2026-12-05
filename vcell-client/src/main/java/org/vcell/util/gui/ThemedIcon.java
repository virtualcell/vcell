package org.vcell.util.gui;

import java.awt.Component;
import java.awt.Graphics;

import javax.swing.Icon;

import cbit.vcell.client.laf.VCellColors;

/**
 * An icon drawn in one of two versions, for light themes and for dark ones: black line art, which vanishes on a dark
 * background, has a lighter copy for dark themes. The theme is checked each time it paints, so it follows a theme
 * change without being made again. Both versions are the same size.
 */
public final class ThemedIcon implements Icon {
	private final Icon lightThemeIcon;
	private final Icon darkThemeIcon;

	public ThemedIcon(Icon lightThemeIcon, Icon darkThemeIcon) {
		this.lightThemeIcon = lightThemeIcon;
		this.darkThemeIcon = null == darkThemeIcon ? lightThemeIcon : darkThemeIcon;
	}

	/** The version for the current theme. */
	public Icon current() {
		return VCellColors.isDarkTheme() ? this.darkThemeIcon : this.lightThemeIcon;
	}

	@Override
	public void paintIcon(Component component, Graphics graphics, int x, int y) {
		this.current().paintIcon(component, graphics, x, y);
	}

	@Override
	public int getIconWidth() {
		return this.lightThemeIcon.getIconWidth();
	}

	@Override
	public int getIconHeight() {
		return this.lightThemeIcon.getIconHeight();
	}
}

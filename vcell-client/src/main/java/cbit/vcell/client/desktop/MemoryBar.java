package cbit.vcell.client.desktop;

import javax.swing.*;
import java.awt.*;
import java.text.DecimalFormat;

/** The status bar's Java memory in use: a percentage, and the amounts while the pointer is over it. */
@SuppressWarnings("serial")
public class MemoryBar extends JProgressBar {
	private long usedBytes = 0, totalBytes = 0;
	private boolean showAmounts = false; // while the pointer is over it

	public MemoryBar() {
		this.setName("JProgressBarMemory");
		this.setMinimum(0);
		this.setStringPainted(true);
		this.setToolTipText("Java memory in use");
		this.addMouseListener(new java.awt.event.MouseAdapter() {
			@Override
			public void mouseEntered(java.awt.event.MouseEvent e) {
				MemoryBar.this.showAmounts = true;
				MemoryBar.this.showUsage();
			}

			@Override
			public void mouseExited(java.awt.event.MouseEvent e) {
				MemoryBar.this.showAmounts = false;
				MemoryBar.this.showUsage();
			}
		});
	}

	/** As StatusUpdater measures it, every few seconds. */
	public void setUsage(long freeBytes, long totalBytes) {
		this.usedBytes = totalBytes - freeBytes;
		this.totalBytes = totalBytes;
		this.showUsage();
	}

	private void showUsage() {
		if (0 >= this.totalBytes) return;
		int percent = (int) (100 * this.usedBytes / this.totalBytes);
		this.setValue(percent);
		this.setString(this.showAmounts ? MemoryBar.fraction(this.usedBytes, this.totalBytes) : MemoryBar.percent(percent));
	}

	// Wide enough for either text at its largest, so switching between them (on hover) or a growing number doesn't
	// resize the bar
	@Override
	public Dimension getPreferredSize() {
		Dimension size = super.getPreferredSize();
		long maxBytes = Runtime.getRuntime().maxMemory();
		FontMetrics metrics = this.getFontMetrics(this.getFont());
		int textWidth = Math.max(metrics.stringWidth(MemoryBar.percent(100)), metrics.stringWidth(MemoryBar.fraction(maxBytes, maxBytes)));
		Insets insets = this.getInsets();
		return new Dimension(Math.max(size.width, metrics.stringWidth("  ") + textWidth + insets.left + insets.right), size.height);
	}

	private static String percent(int percent) {
		return "Memory Usage: " + percent + "%";
	}

	private static String fraction(long usedBytes, long totalBytes) {
		DecimalFormat df = (DecimalFormat) DecimalFormat.getInstance();
		df.setMaximumFractionDigits(1);
		return df.format(usedBytes / 1000000.0) + "MB / " + df.format(totalBytes / 1000000.0) + "MB";
	}
}

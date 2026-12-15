package cbit.vcell.client.desktop;

import cbit.vcell.client.laf.VCellFonts;
import org.vcell.documentation.HelpViewer;

import javax.swing.*;
import java.awt.*;
import java.util.List;

/**
 * VCell's notices ({@link Notices}) in a window's footer (the welcome window's, a model window's status bar): the sign
 * of the most severe one, with how many there are when more than one, hidden with none. When the first notice
 * arrives, or a more severe one, it flashes slowly, {@value #FLASHES} times. Clicking it lists them all, most severe
 * first, then by title, each with what it means and anything to do about it.
 */
@SuppressWarnings("serial")
public class NoticeIndicator extends JButton {
	static final int FLASHES = 7;
	private static final int FLASH_MILLIS = 1400; // one slow fade out and back
	// the flashing is the session's, not a window's: every sign showing flashes together, and a window opened later
	// joins in (or shows it steady, once over); it starts again only when a more severe notice arrives
	private static Notice.Level flashedFor = null; // the most severe level flashed for, null with no notices
	private static long flashStart = 0;
	private final int iconSize = VCellFonts.ems(1.3f);
	private final Runnable listener = this::showNotices;
	private NoticeIcon icon = null;
	private Timer flashing = null;

	/** @param name its name: the window's, as the bridge and tests find it ("WelcomeNotices") */
	public NoticeIndicator(String name) {
		this.setName(name);
		this.putClientProperty("JButton.buttonType", "borderless"); // Aqua: the sign alone, no button around it
		this.setBorderPainted(false);
		this.setContentAreaFilled(false);
		this.setFocusPainted(true);
		this.setMargin(new Insets(0, 2, 0, 2));
		this.setIconTextGap(3);
		this.addActionListener(e -> this.showList());
		this.setVisible(false); // until there is a notice
	}

	// hears the notices while in a window: a closed model window's sign is let go
	@Override
	public void addNotify() {
		super.addNotify();
		Notices.addListener(this.listener);
		this.showNotices();
	}

	@Override
	public void removeNotify() {
		Notices.removeListener(this.listener);
		if (null != this.flashing) this.flashing.stop();
		super.removeNotify();
	}

	// the most severe notice's sign, and how many there are; hidden with none
	private void showNotices() {
		List<Notice> notices = Notices.all();
		this.setVisible(!notices.isEmpty());
		if (notices.isEmpty()) {
			NoticeIndicator.flashedFor = null; // a notice that comes later flashes again
			return;
		}
		Notice.Level highest = notices.get(0).level();
		if (null == this.icon || highest != this.icon.getLevel()) this.icon = new NoticeIcon(highest, this.iconSize);
		this.setIcon(this.icon);
		this.setText(1 == notices.size() ? null : String.valueOf(notices.size()));
		String what = 1 == notices.size() ? notices.get(0).title() : notices.size() + " notices";
		this.setToolTipText(what + ": click to see " + (1 == notices.size() ? "it" : "them"));
		this.getAccessibleContext().setAccessibleName("Notices: " + what);
		this.revalidate();
		// more severe than any flashed for yet: the session's flashing starts again
		if (null == NoticeIndicator.flashedFor || 0 > highest.compareTo(NoticeIndicator.flashedFor)) {
			NoticeIndicator.flashedFor = highest;
			NoticeIndicator.flashStart = System.currentTimeMillis();
		}
		this.flash();
	}

	// the session's FLASHES slow fades, as far as they have still to go, then steady
	private void flash() {
		if (null != this.flashing && this.flashing.isRunning()) return;
		this.flashing = new Timer(40, e -> {
			long elapsed = System.currentTimeMillis() - NoticeIndicator.flashStart;
			boolean done = elapsed >= (long) FLASH_MILLIS * FLASHES;
			double phase = 2 * Math.PI * elapsed / FLASH_MILLIS;
			this.icon.setAlpha(done ? 1f : (float) (0.1 + 0.9 * (0.5 + 0.5 * Math.cos(phase))));
			if (done) ((Timer) e.getSource()).stop();
			this.repaint();
		});
		this.flashing.start();
	}

	// every notice, under its level's heading, in a menu above the sign
	private void showList() {
		List<Notice> notices = Notices.all();
		if (notices.isEmpty()) return;
		JPopupMenu popup = new JPopupMenu();
		popup.setName("WelcomeNoticeList");
		JPanel list = new JPanel(new GridBagLayout());
		list.setBorder(BorderFactory.createEmptyBorder(8, 12, 10, 12));
		GridBagConstraints gbc = new GridBagConstraints();
		gbc.anchor = GridBagConstraints.FIRST_LINE_START;
		int row = 0;
		Notice.Level level = null;
		for (Notice notice : notices) {
			if (notice.level() != level) {
				level = notice.level();
				JLabel heading = new JLabel(level.heading);
				VCellFonts.setCategory(heading, VCellFonts.Category.HEADING); // bold
				gbc.gridx = 0;
				gbc.gridy = row++;
				gbc.gridwidth = 2;
				gbc.insets = new Insets(0 == gbc.gridy ? 0 : 12, 0, 4, 0);
				list.add(heading, gbc);
				gbc.gridwidth = 1;
			}
			gbc.gridx = 0;
			gbc.gridy = row;
			gbc.insets = new Insets(4, 0, 4, 8);
			list.add(new JLabel(new NoticeIcon(notice.level(), VCellFonts.ems(1.6f))), gbc);
			gbc.gridx = 1;
			gbc.insets = new Insets(4, 0, 4, 0);
			list.add(NoticeIndicator.noticeText(notice, popup), gbc);
			row++;
		}
		popup.add(list);
		popup.show(this, 0, -popup.getPreferredSize().height); // above it: it sits in the window's footer
	}

	// the title, what it means, and its buttons under them
	private static JComponent noticeText(Notice notice, JPopupMenu popup) {
		JPanel text = new JPanel(new BorderLayout(0, 4));
		text.setOpaque(false);
		JLabel label = new JLabel("<html><b>" + notice.title() + "</b><div style='width:300px'>" + notice.detail() + "</div></html>");
		text.add(label, BorderLayout.CENTER);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
		buttons.setOpaque(false);
		if (null != notice.action()) buttons.add(NoticeIndicator.button(notice.actionLabel(), popup, notice.action()));
		if (null != notice.helpPage()) {
			if (0 < buttons.getComponentCount()) buttons.add(Box.createHorizontalStrut(6));
			buttons.add(NoticeIndicator.button("Learn more", popup, () -> HelpViewer.showHelp(notice.helpPage())));
		}
		if (0 < buttons.getComponentCount()) text.add(buttons, BorderLayout.SOUTH);
		return text;
	}

	// closes the list, then does it
	private static JButton button(String label, JPopupMenu popup, Runnable action) {
		JButton button = new JButton(label);
		button.addActionListener(e -> {
			popup.setVisible(false);
			action.run();
		});
		return button;
	}
}

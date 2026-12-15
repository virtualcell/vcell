package cbit.vcell.client.desktop;

import javax.swing.SwingUtilities;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The notices VCell has for its user now, from anywhere in the client: posted, replaced and withdrawn by key, and
 * listed by level (alerts first), then by title. Listeners hear every change on the event thread.
 */
public final class Notices {
	private static final Map<String, Notice> notices = new LinkedHashMap<>();
	private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	/** Most severe first, then by title. */
	public static final Comparator<Notice> ORDER = Comparator.comparing(Notice::level)
			.thenComparing(Notice::title, String.CASE_INSENSITIVE_ORDER);

	private Notices() {}

	/** Shows a notice, or replaces the one with its key. */
	public static void post(Notice notice) {
		synchronized (Notices.notices) {
			Notices.notices.put(notice.key(), notice);
		}
		Notices.changed();
	}

	/** Takes the notice with this key away, if there is one. */
	public static void withdraw(String key) {
		synchronized (Notices.notices) {
			if (null == Notices.notices.remove(key)) return;
		}
		Notices.changed();
	}

	/** Every notice, most severe first, then by title. */
	public static List<Notice> all() {
		List<Notice> sorted;
		synchronized (Notices.notices) {
			sorted = new ArrayList<>(Notices.notices.values());
		}
		sorted.sort(ORDER);
		return sorted;
	}

	/** The most severe level among the notices, or null with none. */
	public static Notice.Level highest() {
		List<Notice> all = Notices.all();
		return all.isEmpty() ? null : all.get(0).level();
	}

	public static void addListener(Runnable listener) {
		Notices.listeners.add(listener);
	}

	public static void removeListener(Runnable listener) {
		Notices.listeners.remove(listener);
	}

	private static void changed() {
		SwingUtilities.invokeLater(() -> {
			for (Runnable listener : Notices.listeners) listener.run();
		});
	}
}

/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package org.vcell.client.debug;

import java.awt.AWTEvent;
import java.awt.Dialog;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowEvent;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import javax.swing.SwingUtilities;

/**
 * What happened in the client while the bridge acted on it: the windows that opened or closed, and the exceptions
 * thrown. Every acting endpoint reports these in its reply, so a caller learns that a click opened a dialog or threw
 * on the event thread from the click's own answer, instead of sleeping, listing windows and grepping the log.
 *
 * <p>Installed only when the bridge starts ({@link SwingDebugBridge#startIfEnabled()}), so a normal launch never
 * registers any of it.
 */
final class BridgeEvents {

	/** How many exceptions are kept; older ones are dropped. */
	private static final int MAX_EXCEPTIONS = 50;
	/** Longest settle an action reply will wait for, whatever the caller asks. */
	private static final long MAX_SETTLE_MS = 5_000;
	/** Longest {@code wait=newWindow|windowClosed} an action reply will block for. */
	static final long MAX_WAIT_MS = 600_000;

	/** Counts window showings: each time a window is shown it gets the next number. */
	private static final AtomicLong windowSeq = new AtomicLong();
	private static final Map<Window, Long> shownAt = Collections.synchronizedMap(new WeakHashMap<>());

	private static final AtomicLong exceptionSeq = new AtomicLong();
	private static final Deque<Caught> exceptions = new ArrayDeque<>();

	private static boolean installed;

	private BridgeEvents() {
	}

	/** One exception seen in the client. */
	static final class Caught {
		final long seq;
		final long timeMs = System.currentTimeMillis();
		final String thread;
		final String source;
		final String summary;
		/** Where to start reading; for a printed trace, improved as later frames arrive. */
		volatile String at;

		Caught(long seq, String thread, String source, Throwable t) {
			this(seq, thread, source, t.getClass().getName() + (t.getMessage() == null ? "" : ": " + firstLine(t.getMessage())),
					topFrame(t));
		}

		Caught(long seq, String thread, String source, String summary, String at) {
			this.seq = seq;
			this.thread = thread;
			this.source = source;
			this.summary = summary;
			this.at = at;
		}

		String json() {
			return "{\"thread\":\"" + SwingInspector.escape(thread) + "\",\"edt\":" + thread.startsWith("AWT-EventQueue")
					+ ",\"source\":\"" + source + "\",\"exception\":\"" + SwingInspector.escape(summary)
					+ "\",\"at\":\"" + SwingInspector.escape(at) + "\"}";
		}
	}

	/**
	 * Start watching windows and exceptions. Safe to call more than once. Never throws: the bridge is a debug aid and
	 * must not stop the client.
	 */
	static synchronized void install() {
		if (installed) {
			return;
		}
		installed = true;
		// A window's showing: WINDOW_OPENED the first time, COMPONENT_SHOWN on every setVisible(true) after that (a
		// dialog VCell keeps and shows again). Toolkit-wide listening also makes AWT post COMPONENT_SHOWN at all.
		Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
			if (e.getSource() instanceof Window && !isPopup((Window) e.getSource())
					&& (e.getID() == WindowEvent.WINDOW_OPENED || e.getID() == ComponentEvent.COMPONENT_SHOWN)) {
				shownAt.put((Window) e.getSource(), windowSeq.incrementAndGet());
			}
		}, AWTEvent.WINDOW_EVENT_MASK | AWTEvent.COMPONENT_EVENT_MASK);
		installUncaughtHandler();
		installLogTap();
		installPrintedTraceTap();
	}

	/**
	 * Stack traces printed to standard out or error. Much of VCell catches an exception and calls printStackTrace (the
	 * client then shows an error dialog, or nothing), and those never reach a logger or an uncaught-exception handler.
	 * The streams are passed through unchanged; only lines shaped like a trace's first two lines are noted.
	 */
	private static void installPrintedTraceTap() {
		try {
			Charset cs = org.vcell.util.logging.ConsoleCapture.getInstance().isRedirectedStandardOutErr()
					? StandardCharsets.UTF_8 : Charset.defaultCharset();
			PrintStream out = System.out;
			PrintStream err = System.err;
			PrintStream teeErr = new PrintStream(new TraceTap(err), true, cs);
			System.setErr(teeErr);
			System.setOut(out == err ? teeErr : new PrintStream(new TraceTap(out), true, cs));
		} catch (Throwable t) {
			// leave the streams alone: uncaught and logged exceptions are still reported
		}
	}

	/** First line of a printed stack trace: {@code some.pkg.SomeException[: message]}. */
	private static final Pattern TRACE_HEADER =
			Pattern.compile("^(?:[a-zA-Z_$][\\w$]*\\.)+[\\w$]*(?:Exception|Error|Throwable)[\\w$]*(?::.*)?$");

	/** Passes bytes through to a stream, and notes each printed stack trace by its header line and first frames. */
	static final class TraceTap extends OutputStream {
		private final PrintStream target;
		private final ThreadLocal<ByteArrayOutputStream> line = ThreadLocal.withInitial(ByteArrayOutputStream::new);
		private final ThreadLocal<String> header = new ThreadLocal<>();
		private final ThreadLocal<Caught> current = new ThreadLocal<>();

		TraceTap(PrintStream target) {
			this.target = target;
		}

		@Override
		public void write(int b) {
			target.write(b);
			take(b);
		}

		@Override
		public void write(byte[] b, int off, int len) {
			target.write(b, off, len);
			for (int i = off; i < off + len; i++) {
				take(b[i]);
			}
		}

		@Override
		public void flush() {
			target.flush();
		}

		private void take(int b) {
			ByteArrayOutputStream buf = line.get();
			if (b == '\n') {
				String text = new String(buf.toByteArray(), StandardCharsets.UTF_8);
				buf.reset();
				try {
					onLine(text.endsWith("\r") ? text.substring(0, text.length() - 1) : text);
				} catch (RuntimeException e) {
					// never let noting a trace break the stream it is printed on
				}
			} else if (buf.size() < 4096) {
				buf.write(b);
			}
		}

		void onLine(String text) {
			String trimmed = text.trim();
			if (trimmed.startsWith("at ") && (text.startsWith("\t") || text.startsWith(" "))) {
				String frame = trimmed.substring(3);
				String pending = header.get();
				if (pending != null) {
					header.remove();
					current.set(recordPrinted(Thread.currentThread().getName(), pending, frame));
				} else {
					Caught c = current.get();
					if (c != null && !isVCellFrame(c.at) && isVCellFrame(frame)) {
						c.at = frame;
					}
				}
			} else if (trimmed.startsWith("Caused by:") || trimmed.startsWith("Suppressed:") || trimmed.startsWith("...")) {
				header.remove(); // the rest of the same trace
			} else if (TRACE_HEADER.matcher(trimmed).matches()) {
				header.set(trimmed);
				current.remove();
			} else {
				header.remove();
				current.remove();
			}
		}
	}

	private static boolean isVCellFrame(String frame) {
		return frame != null && (frame.startsWith("cbit.")
				|| frame.startsWith("org.vcell.") && !frame.startsWith("org.vcell.client.debug."));
	}

	/** A printed trace, unless it is the print-out of one already reported as uncaught or logged (or null). */
	private static Caught recordPrinted(String thread, String summary, String frame) {
		synchronized (exceptions) {
			long now = System.currentTimeMillis();
			for (Caught c : exceptions) {
				if (now - c.timeMs < 5_000 && c.summary.equals(firstLine(summary))) {
					return null;
				}
			}
			Caught c = new Caught(exceptionSeq.incrementAndGet(), thread, "printed", firstLine(summary), frame);
			exceptions.addLast(c);
			while (exceptions.size() > MAX_EXCEPTIONS) {
				exceptions.removeFirst();
			}
			return c;
		}
	}

	/**
	 * Uncaught exceptions on any thread, the event thread's included (an exception that escapes a listener ends up
	 * here). Chained: whatever handled them before still does.
	 */
	private static void installUncaughtHandler() {
		final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
		Thread.setDefaultUncaughtExceptionHandler((thread, t) -> {
			record(thread.getName(), "uncaught", t);
			if (previous != null) {
				previous.uncaughtException(thread, t);
			} else if (!(t instanceof ThreadDeath)) {
				// what ThreadGroup.uncaughtException does when no default handler is set
				System.err.print("Exception in thread \"" + thread.getName() + "\" ");
				t.printStackTrace(System.err);
			}
		});
	}

	/**
	 * Exceptions the client caught and logged at ERROR with the throwable attached: most of VCell's failures end there
	 * (and in an error dialog) rather than escaping. The bridge's own logging is left out.
	 */
	private static void installLogTap() {
		try {
			org.apache.logging.log4j.spi.LoggerContext spi = org.apache.logging.log4j.LogManager.getContext(false);
			if (!(spi instanceof org.apache.logging.log4j.core.LoggerContext)) {
				return;
			}
			org.apache.logging.log4j.core.LoggerContext ctx = (org.apache.logging.log4j.core.LoggerContext) spi;
			org.apache.logging.log4j.core.Appender tap = new org.apache.logging.log4j.core.appender.AbstractAppender(
					"swing-debug-bridge-exceptions", null, null, true,
					org.apache.logging.log4j.core.config.Property.EMPTY_ARRAY) {
				@Override
				public void append(org.apache.logging.log4j.core.LogEvent event) {
					Throwable t = event.getThrown();
					String logger = event.getLoggerName();
					if (t != null && (logger == null || !logger.startsWith("org.vcell.client.debug"))) {
						record(event.getThreadName(), "log", t);
					}
				}
			};
			tap.start();
			ctx.getConfiguration().getRootLogger().addAppender(tap, org.apache.logging.log4j.Level.ERROR, null);
			ctx.updateLoggers();
		} catch (Throwable t) {
			// no log4j core at run time: uncaught exceptions are still reported
		}
	}

	static void record(String thread, String source, Throwable t) {
		synchronized (exceptions) {
			exceptions.addLast(new Caught(exceptionSeq.incrementAndGet(), String.valueOf(thread), source, t));
			while (exceptions.size() > MAX_EXCEPTIONS) {
				exceptions.removeFirst();
			}
		}
	}

	/**
	 * A window Swing makes to show a pop-up menu, drop-down or tooltip that doesn't fit inside its owner: not a window
	 * anyone opens or waits for, so it never counts as a new or closed window, or as the newest.
	 */
	static boolean isPopup(Window w) {
		return w.getClass().getName().startsWith("javax.swing.Popup$");
	}

	/** The showing number of a window: higher is more recent; 0 if it was shown before the bridge started. */
	static long shownSeq(Window w) {
		Long seq = shownAt.get(w);
		return seq == null ? 0 : seq;
	}

	static long windowSeq() {
		return windowSeq.get();
	}

	/** The state before an action, to compare the state after it with. */
	static final class Snapshot {
		final long windowSeq;
		final long exceptionSeq;
		final Set<Window> showing;

		private Snapshot(long windowSeq, long exceptionSeq, Set<Window> showing) {
			this.windowSeq = windowSeq;
			this.exceptionSeq = exceptionSeq;
			this.showing = showing;
		}
	}

	static Snapshot snapshot() {
		return new Snapshot(windowSeq.get(), exceptionSeq.get(), showingNow());
	}

	// Read off the event thread on purpose: a busy EDT must not hold an action's reply back further than the action.
	private static Set<Window> showingNow() {
		Set<Window> out = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Window w : Window.getWindows()) {
			if (w.isShowing() && !isPopup(w)) {
				out.add(w);
			}
		}
		return out;
	}

	/** Windows showing now that were not showing at the snapshot, or were shown again since it. */
	static List<Window> openedSince(Snapshot before) {
		List<Window> out = new ArrayList<>();
		for (Window w : Window.getWindows()) {
			if (w.isShowing() && !isPopup(w) && (!before.showing.contains(w) || shownSeq(w) > before.windowSeq)) {
				out.add(w);
			}
		}
		return out;
	}

	static List<Window> closedSince(Snapshot before) {
		List<Window> out = new ArrayList<>();
		for (Window w : before.showing) {
			if (!w.isShowing()) {
				out.add(w);
			}
		}
		return out;
	}

	static List<Caught> exceptionsSince(long seq) {
		List<Caught> out = new ArrayList<>();
		synchronized (exceptions) {
			for (Caught c : exceptions) {
				if (c.seq > seq) {
					out.add(c);
				}
			}
		}
		return out;
	}

	/**
	 * Wait for the event thread to run everything queued before now, twice (the first batch may queue more), but no
	 * longer than {@code maxMs}. Unlike {@link SwingInspector#waitForIdle()}, a busy event thread cannot hold the
	 * caller for longer than that.
	 *
	 * @return true if the event thread drained in time
	 */
	static boolean idleWithin(long maxMs) {
		if (SwingUtilities.isEventDispatchThread()) {
			return true;
		}
		long deadline = System.currentTimeMillis() + maxMs;
		for (int round = 0; round < 2; round++) {
			CountDownLatch done = new CountDownLatch(1);
			SwingUtilities.invokeLater(done::countDown);
			try {
				if (!done.await(Math.max(0, deadline - System.currentTimeMillis()), TimeUnit.MILLISECONDS)) {
					return false;
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return false;
			}
		}
		return true;
	}

	/**
	 * What an action did, as JSON members to add to its reply: {@code since} (pass it to {@code /waitFor?newWindow=1}
	 * to wait for a window this action opens later), {@code newWindows}, {@code closedWindows} and {@code exceptions}.
	 *
	 * @param settleMs how long to let the action's effects land: the event thread drained, then the rest of this time
	 * @param wait     {@code newWindow} or {@code windowClosed} to block until one, up to {@code timeoutMs}; else null
	 */
	static String effects(Snapshot before, long settleMs, String wait, long timeoutMs) {
		long start = System.currentTimeMillis();
		long settle = Math.max(0, Math.min(settleMs, MAX_SETTLE_MS));
		boolean idle = idleWithin(Math.max(settle, 2_000));
		sleepUntil(start + settle);
		Boolean waitSatisfied = null;
		if (wait != null) {
			long deadline = start + Math.max(0, Math.min(timeoutMs, MAX_WAIT_MS));
			while (true) {
				boolean done = "newWindow".equals(wait) ? !openedSince(before).isEmpty() : !closedSince(before).isEmpty();
				if (done || System.currentTimeMillis() >= deadline) {
					waitSatisfied = done;
					break;
				}
				sleepUntil(System.currentTimeMillis() + 100);
			}
			if (waitSatisfied) {
				// the window's contents are built by events queued behind its showing
				idleWithin(2_000);
			}
		}
		final List<Window> opened = openedSince(before);
		final List<Window> closed = closedSince(before);
		StringBuilder sb = new StringBuilder(256);
		sb.append("\"since\":").append(before.windowSeq);
		if (waitSatisfied != null) {
			sb.append(",\"waitSatisfied\":").append(waitSatisfied);
		}
		if (!idle) {
			sb.append(",\"edtBusy\":true");
		}
		sb.append(",\"newWindows\":");
		appendWindows(sb, opened);
		sb.append(",\"closedWindows\":");
		appendWindows(sb, closed);
		sb.append(",\"exceptions\":[");
		List<Caught> thrown = exceptionsSince(before.exceptionSeq);
		for (int i = 0; i < thrown.size(); i++) {
			if (i > 0) {
				sb.append(',');
			}
			sb.append(thrown.get(i).json());
		}
		sb.append(']');
		return sb.toString();
	}

	private static void appendWindows(StringBuilder sb, List<Window> windows) {
		sb.append('[');
		for (int i = 0; i < windows.size(); i++) {
			if (i > 0) {
				sb.append(',');
			}
			Window w = windows.get(i);
			sb.append("{\"id\":\"").append(SwingInspector.idFor(w))
					.append("\",\"class\":\"").append(SwingInspector.escape(BridgeScope.typeName(w)))
					.append("\",\"title\":\"").append(SwingInspector.escape(BridgeScope.titleOf(w))).append('"');
			if (w instanceof Dialog && ((Dialog) w).isModal()) {
				sb.append(",\"modal\":true");
			}
			sb.append('}');
		}
		sb.append(']');
	}

	/** Add members to a JSON object reply; a reply that is not an object is returned unchanged. */
	static String splice(String json, String members) {
		String trimmed = json.trim();
		if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
			return json;
		}
		String body = trimmed.substring(0, trimmed.length() - 1);
		boolean empty = body.trim().equals("{");
		return body + (empty ? "" : ",") + members + "}";
	}

	private static void sleepUntil(long when) {
		long ms = when - System.currentTimeMillis();
		if (ms <= 0) {
			return;
		}
		try {
			Thread.sleep(ms);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private static String firstLine(String s) {
		int nl = s.indexOf('\n');
		String line = nl < 0 ? s : s.substring(0, nl);
		return line.length() > 200 ? line.substring(0, 200) + "…" : line;
	}

	/** The first frame in VCell's own code, else the first frame: where to start reading. */
	private static String topFrame(Throwable t) {
		StackTraceElement[] frames = t.getStackTrace();
		if (frames.length == 0) {
			return "";
		}
		for (StackTraceElement f : frames) {
			if (isVCellFrame(f.getClassName())) {
				return f.toString();
			}
		}
		return frames[0].toString();
	}
}

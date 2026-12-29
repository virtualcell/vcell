package cbit.vcell.client.desktop.simulation;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * A yes/no question about this computer that may be slow to answer (e.g. is docker installed, when the
 * PATH has network shares), asked by code on the Swing event thread. {@link #get} never waits: it gives
 * the last known answer and runs the check on another thread when there is none.
 * <p>
 * "Yes" is kept for the session. "No" is checked again once it is older than the retry time, so
 * software installed while VCell runs is noticed.
 */
class BackgroundCheck {

	private static final Logger lg = LogManager.getLogger(BackgroundCheck.class);

	enum Answer { UNKNOWN, YES, NO }

	private final BooleanSupplier check;
	private final long retryMillis;
	private final Executor background;
	private final Executor listenerThread;
	private final LongSupplier clockMillis;

	private Answer answer = Answer.UNKNOWN;
	private long answeredAt;
	private boolean running;
	private final List<Runnable> listeners = new ArrayList<>();

	/**
	 * @param background     where the check runs
	 * @param listenerThread where listeners are told that it finished
	 * @param clockMillis    a clock that never goes backwards
	 */
	BackgroundCheck(BooleanSupplier check, long retryMillis, Executor background, Executor listenerThread, LongSupplier clockMillis) {
		this.check = check;
		this.retryMillis = retryMillis;
		this.background = background;
		this.listenerThread = listenerThread;
		this.clockMillis = clockMillis;
	}

	/**
	 * @param whenChanged told once, if a check now running gives a different answer from the one returned
	 * @return the last known answer, at once
	 */
	synchronized Answer get(Runnable whenChanged) {
		boolean stale = answer == Answer.UNKNOWN
				|| (answer == Answer.NO && clockMillis.getAsLong() - answeredAt >= retryMillis);
		if (stale && !running) {
			running = true;
			background.execute(this::runCheck);
		}
		if (running && !listeners.contains(whenChanged)) {
			listeners.add(whenChanged);
		}
		return answer;
	}

	private void runCheck() {
		boolean yes = false;
		try {
			yes = check.getAsBoolean();
		} catch (RuntimeException e) {
			lg.warn("background check failed", e);
		}
		List<Runnable> toTell;
		synchronized (this) {
			Answer newAnswer = yes ? Answer.YES : Answer.NO;
			toTell = newAnswer == answer ? List.of() : new ArrayList<>(listeners);
			listeners.clear();
			answer = newAnswer;
			answeredAt = clockMillis.getAsLong();
			running = false;
		}
		toTell.forEach(listenerThread::execute);
	}
}

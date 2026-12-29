package cbit.vcell.client.desktop.simulation;

import cbit.vcell.client.desktop.simulation.BackgroundCheck.Answer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Queue;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("Fast")
public class BackgroundCheckTest {

	private final Queue<Runnable> background = new ArrayDeque<>();
	private boolean installed = false;
	private long now = 0;
	private int checks = 0;
	private int told = 0;
	private final Runnable listener = () -> told++;
	private final BackgroundCheck check = new BackgroundCheck(() -> { checks++; return installed; }, 1000,
			background::add, Runnable::run, () -> now);

	@Test
	public void testNeverRunsTheCheckInTheCaller() {
		assertEquals(Answer.UNKNOWN, check.get(listener));
		assertEquals(Answer.UNKNOWN, check.get(listener));
		assertEquals(0, checks);
		assertEquals(1, background.size(), "one check at a time");
		background.remove().run();
		assertEquals(1, told);
		assertEquals(Answer.NO, check.get(listener));
		assertEquals(0, background.size(), "a recent No is not checked again");
	}

	@Test
	public void testNoIsCheckedAgainLater() {
		check.get(listener);
		background.remove().run();
		now = 1000;
		assertEquals(Answer.NO, check.get(listener));
		background.remove().run();
		assertEquals(1, told, "same answer: nobody told");
		now = 2000;
		installed = true;
		check.get(listener);
		background.remove().run();
		assertEquals(2, told);
		now = 1000000;
		assertEquals(Answer.YES, check.get(listener));
		assertEquals(0, background.size(), "Yes is kept");
	}

	@Test
	public void testFailedCheckIsNo() {
		BackgroundCheck failing = new BackgroundCheck(() -> { throw new IllegalStateException("test"); }, 1000,
				background::add, Runnable::run, () -> now);
		failing.get(listener);
		background.remove().run();
		assertEquals(Answer.NO, failing.get(listener));
	}
}

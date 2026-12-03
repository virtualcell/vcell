package cbit.vcell.simdata;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

/**
 * The probe's peak when a measurement starts while an evaluation is running (#2422 re-review): the running frame's
 * bytes, counted in the earlier measurement, are not subtracted from the new one when it ends. Before the fix this
 * answered 50 (frame A's 100 subtracted from B's 50, then C's 80 added to -50); it must answer 130, B and C together.
 */
@Tag("Fast")
@Isolated
public class FunctionEvaluationProbeTest {

	@Test
	public void aFrameFromAnEarlierMeasurementDoesNotLowerTheNextOnesPeak() {
		try {
			FunctionEvaluationProbe.start();
			FunctionEvaluationProbe.Frame a = FunctionEvaluationProbe.frameForTesting();
			a.hold(100);
			FunctionEvaluationProbe.start();   // a new measurement while frame a is still running
			FunctionEvaluationProbe.Frame b = FunctionEvaluationProbe.frameForTesting();
			b.hold(50);
			a.close();
			FunctionEvaluationProbe.Frame c = FunctionEvaluationProbe.frameForTesting();
			c.hold(80);
			assertEquals(130, FunctionEvaluationProbe.stop());
			b.close();
			c.close();
		} finally {
			FunctionEvaluationProbe.stop();
		}
	}

	@Test
	public void framesAddUpAndRelease() {
		try {
			FunctionEvaluationProbe.start();
			FunctionEvaluationProbe.Frame outer = FunctionEvaluationProbe.frameForTesting();
			outer.hold(40);
			FunctionEvaluationProbe.Frame inner = FunctionEvaluationProbe.frameForTesting();
			inner.hold(60);
			inner.close();
			outer.hold(10);
			outer.close();
			FunctionEvaluationProbe.Frame later = FunctionEvaluationProbe.frameForTesting();
			later.hold(90);
			later.close();
			assertEquals(100, FunctionEvaluationProbe.stop(), "40 + 60 at once; later frames start from zero");
		} finally {
			FunctionEvaluationProbe.stop();
		}
	}
}

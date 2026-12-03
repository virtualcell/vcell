package org.vcell.vis.sampling;

/**
 * How many values one kymograph may return, and the stride over the saved times that keeps it under that.
 * Shared by every server that samples kymographs, so they refuse and suggest alike.
 */
public final class KymographLimits {

	/** Samples × returned times per kymograph; {@code -Dvcell.fieldViewer.maxKymographValues} overrides it. */
	public static final int DEFAULT_MAX_KYMOGRAPH_VALUES = 500_000;

	/**
	 * Raised when a kymograph would return more values than {@link #maxKymographValues()}; a 400 whose JSON
	 * also carries {@code suggestedTstep}, the smallest stride over the saved times that fits.
	 */
	public static final class TooManyValuesException extends IllegalArgumentException {
		private static final long serialVersionUID = 1L;
		public final int suggestedTstep;

		public TooManyValuesException(String message, int suggestedTstep) {
			super(message);
			this.suggestedTstep = suggestedTstep;
		}
	}

	private KymographLimits() {
	}

	public static int maxKymographValues() {
		return Integer.getInteger("vcell.fieldViewer.maxKymographValues", DEFAULT_MAX_KYMOGRAPH_VALUES);
	}

	/**
	 * How many of {@code nTimes} saved times a stride of {@code tstep} returns: indices 0, k, 2k, … as
	 * {@code TimeSeriesJobSpec} steps.
	 */
	public static int strideCount(int nTimes, int tstep) {
		return (nTimes - 1) / tstep + 1;
	}

	/**
	 * Refuses a kymograph of {@code nSamples} over the times a stride returns when that is more values than
	 * the limit, suggesting the smallest stride that fits.
	 */
	public static void checkValueLimit(int nSamples, int nTimes, int tstep) {
		int limit = maxKymographValues();
		if ((long) nSamples * strideCount(nTimes, tstep) <= limit) {
			return;
		}
		if (nSamples > limit) {
			throw new IllegalArgumentException("the line has " + nSamples + " samples, more than the limit of "
					+ limit + " values per kymograph; draw a shorter line");
		}
		int k = Math.max(tstep + 1, (int) Math.ceil((double) nSamples * nTimes / limit));
		while ((long) nSamples * strideCount(nTimes, k) > limit) {
			k++;
		}
		throw new TooManyValuesException(nSamples + " samples × " + strideCount(nTimes, tstep) + " times is more than "
				+ limit + " values; use tstep=" + k, k);
	}
}

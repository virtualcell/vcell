package org.vcell.vis.sampling;

/** The two JSON writing helpers the sampling classes share with the servers that answer with them. */
public final class SamplingJson {

	private SamplingJson() {
	}

	/** JSON has no NaN or Infinity literal, so non-finite values (blanked cells) go out as null. */
	public static void appendDoubles(StringBuilder sb, double[] values, int count) {
		sb.append('[');
		for (int i = 0; i < count; i++) {
			if (i > 0) {
				sb.append(',');
			}
			if (Double.isFinite(values[i])) {
				sb.append(values[i]);
			} else {
				sb.append("null");
			}
		}
		sb.append(']');
	}

	public static String jsonEscape(String s) {
		return String.valueOf(s).replace("\\", "\\\\").replace("\"", "\\\"");
	}
}

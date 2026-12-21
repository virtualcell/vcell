package org.vcell.restq.v0;

import cbit.vcell.simdata.DataSetTimeSeries;
import org.vcell.restq.v0.rep.SimDataValuesRepresentation;

import java.util.Arrays;

/** A job's values for tests: {@code names[0]} is time ({@code t}), as {@link DataSetTimeSeries} always makes it. */
final class V0PagesTestValues {

	private V0PagesTestValues() {
	}

	static SimDataValuesRepresentation of(String[] names, double[][] values) {
		DataSetTimeSeries.DataSetPostProcessData data = new DataSetTimeSeries.DataSetPostProcessData() {
			@Override
			public double[] getTimes() {
				return values[0];
			}

			@Override
			public String[] getVariableStatNames() {
				return Arrays.copyOfRange(names, 1, names.length);
			}

			@Override
			public double[] getVariableStatValues(String varName) {
				return values[Arrays.asList(names).indexOf(varName)];
			}
		};
		return new SimDataValuesRepresentation(new DataSetTimeSeries(null, data));
	}
}

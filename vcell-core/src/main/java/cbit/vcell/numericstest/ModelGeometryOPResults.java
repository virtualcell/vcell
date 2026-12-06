package cbit.vcell.numericstest;

import org.vcell.util.document.KeyValue;

public class ModelGeometryOPResults extends TestSuiteOPResults {
	private static final long serialVersionUID = 700295568304464619L;

	KeyValue geometryKey;
	public ModelGeometryOPResults(KeyValue geometryKey) {
		super(null);
		this.geometryKey = geometryKey;
	}
	public KeyValue getGeometryKey(){
		return geometryKey;
	}
}

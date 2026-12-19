package cbit.vcell.export.v2mapping;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.vcell.util.Coordinate;
import org.vcell.util.Range;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.image.DisplayPreferences;
import cbit.vcell.export.server.ASCIISpecs;
import cbit.vcell.export.server.ExportEnums;
import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.export.server.ExportParamScanInfo;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.export.server.FormatSpecificSpecs;
import cbit.vcell.export.server.GeometrySpecs;
import cbit.vcell.export.server.HumanReadableExportData;
import cbit.vcell.export.server.ImageSpecs;
import cbit.vcell.export.server.MovieSpecs;
import cbit.vcell.export.server.N5Specs;
import cbit.vcell.export.server.PLYSpecs;
import cbit.vcell.export.server.RasterSpecs;
import cbit.vcell.export.server.SimNameSimDataID;
import cbit.vcell.export.server.TimeSpecs;
import cbit.vcell.export.server.VariableSpecs;
import cbit.vcell.geometry.CurveSelectionInfo;
import cbit.vcell.geometry.Line;
import cbit.vcell.geometry.SinglePoint;
import cbit.vcell.math.VariableType;
import cbit.vcell.simdata.SpatialSelection;
import cbit.vcell.simdata.SpatialSelectionVolume;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solvers.CartesianMesh;

/**
 * Export specifications as the desktop builds them, for {@link ExportSpecsV2MappingTest}: one per
 * {@code FormatSpecificSpecs} subclass, and the builders the test uses for the others. These are the export builders
 * of the RPC wire-compatibility gate's samples (removed with RPC, plan §5.1.2 item 3, D-26), built here in code rather
 * than read from the serialized fixtures. Fixed values only.
 */
final class ExportSpecsSamples {

	private ExportSpecsSamples() { }

	static final User USER = new User("rpcwire-sample", new KeyValue("1001"));
	static final VCSimulationDataIdentifier VCDATA_ID =
			new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue("2026120601"), USER), 0);

	/** CSV export (ASCIISpecs) of two spatial selections (a point and a line) with parameter-scan info. */
	static ExportSpecs exportAscii() throws Exception {
		CartesianMesh mesh = mesh2d();
		SpatialSelection point = new SpatialSelectionVolume(new CurveSelectionInfo(new SinglePoint(new Coordinate(1.0, 2.0, 0.0))), VariableType.VOLUME, mesh);
		SpatialSelection line = new SpatialSelectionVolume(new CurveSelectionInfo(new Line(new Coordinate(-5.0, -5.0, 0.0), new Coordinate(5.0, 4.0, 0.0))),
				VariableType.VOLUME, mesh);
		SimNameSimDataID simNameSimDataID = new SimNameSimDataID("sim one", VCDATA_ID.getVcSimID(),
				new ExportParamScanInfo(new int[] {0, 1}, 0, new String[] {"k1"}, new String[][] {{"1.0"}, {"2.0"}}));
		return export(ExportFormat.CSV, new ASCIISpecs(new SimNameSimDataID[] {simNameSimDataID}, ExportEnums.ExportableDataType.PDE_VARIABLE_DATA,
						ExportFormat.CSV, new int[] {0, 1}, ASCIISpecs.CsvRoiLayout.var_time_val, false, false),
				new GeometrySpecs(new SpatialSelection[] {point, line}, 2, 0, ExportEnums.GeometryMode.GEOMETRY_SELECTIONS), null);
	}

	/** GIF image export (ImageSpecs) of one slice with display preferences. */
	static ExportSpecs exportImage() {
		return export(ExportFormat.GIF, new ImageSpecs(new DisplayPreferences[] {prefs()}, ExportFormat.GIF,
						ExportEnums.CompressionFormats.COMPRESSED_GIF_DEFAULT, ExportEnums.MirroringMethod.NO_MIRRORING, 0.0, 0, 1, 2, 1, 0, 1.0f, false, 0),
				new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_SLICE), null);
	}

	/** QuickTime movie export (MovieSpecs) with mirroring. */
	static ExportSpecs exportMovie() {
		return export(ExportFormat.QUICKTIME, new MovieSpecs(10.0, true, new DisplayPreferences[] {prefs()}, ExportFormat.QUICKTIME,
						ExportEnums.MirroringMethod.MIRROR_LEFT, 1, 1, 1, 0, 0, 0.8f, false, 0),
				new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_SLICE), null);
	}

	/** N5 export (N5Specs) of the full geometry, with HumanReadableExportData. */
	static ExportSpecs exportN5() {
		return export(ExportFormat.N5, new N5Specs(ExportEnums.ExportableDataType.PDE_VARIABLE_DATA, ExportFormat.N5, N5Specs.CompressionLevel.GZIP, "rpcwire-dataset"),
				new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_FULL),
				new HumanReadableExportData("sim one", "app one", "model one", new ArrayList<>(List.of("k1=2.0", "k2=0.5")),
						"rpcwire-dataset", "Spatial", false, new TreeMap<>(Map.of(0, "EC", 1, "Cyt"))));
	}

	/** PLY export (PLYSpecs) with textures. */
	static ExportSpecs exportPly() {
		return export(ExportFormat.PLY, new PLYSpecs(true, new DisplayPreferences[] {prefs()}),
				new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_FULL), null);
	}

	/** NRRD raster export (RasterSpecs), one file per variable. */
	static ExportSpecs exportRaster() {
		return export(ExportFormat.NRRD, new RasterSpecs(ExportEnums.RasterFormats.NRRD_BY_VARIABLE, true),
				new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_FULL), null);
	}

	static ExportSpecs export(ExportFormat format, FormatSpecificSpecs specs, GeometrySpecs geometry, HumanReadableExportData human) {
		return new ExportSpecs(VCDATA_ID, format, new VariableSpecs(new String[] {"Ca", "IP3"}, ExportEnums.VariableMode.VARIABLE_MULTI),
				new TimeSpecs(1, 3, new double[] {0.0, 2.5, 5.0, 7.5, 10.0}, ExportEnums.TimeMode.TIME_RANGE), geometry, specs,
				"sim one", "app one", human);
	}

	static DisplayPreferences prefs() {
		return new DisplayPreferences("Blue-Green-Red", new Range(0.0, 12.5), new int[] {0xff0000, 0x00ff00}, false, true);
	}

	static CartesianMesh mesh2d() throws Exception {
		return CartesianMesh.readFromFiles(input("mesh2d.mesh"), input("mesh2d.meshmetrics"), input("mesh2d.subdomains"));
	}

	/** A mesh file, copied from the test classpath to a temporary file. */
	private static File input(String name) throws IOException {
		String resource = "export-v2-mapping/" + name;
		try (InputStream in = ExportSpecsSamples.class.getClassLoader().getResourceAsStream(resource)) {
			if (in == null) throw new IllegalStateException("missing test resource " + resource);
			Path dir = Files.createTempDirectory("export-v2-mapping");
			Path f = dir.resolve(name);
			Files.copy(in, f, StandardCopyOption.REPLACE_EXISTING);
			f.toFile().deleteOnExit();
			dir.toFile().deleteOnExit();
			return f.toFile();
		}
	}
}

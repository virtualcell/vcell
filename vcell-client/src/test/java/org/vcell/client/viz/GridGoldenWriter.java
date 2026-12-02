package org.vcell.client.viz;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.vcell.vis.mapping.vcell.CartesianMeshMapping;
import org.vcell.vis.vcell.CartesianMeshBuilder;
import org.vcell.vis.vcell.SubdomainInfo;
import org.vcell.vis.vismesh.thrift.VisMesh;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import cbit.vcell.simdata.VCDataManager;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.MembraneElement;

/**
 * The reference for the browser's grid builder ({@code webapp-viewer/grid.js}, the hosted viewer design's HV-4):
 * for every finite-volume fixture the field viewer serves, the mesh tables the grid is built from and the grid
 * today's {@code /grid} answers for each of the run's domains.
 * <p>
 * Writes one {@code <role>.json} per fixture into the directory named on the command line:
 * <pre>
 * { "role", "sim",
 *   "mesh":             { dimension, size, origin, extent, volumeRegions: [{index, subdomain}],
 *                         membraneRegions: [{index, membrane, insideVolumeRegion, outsideVolumeRegion}] },
 *   "volumeElements":   { "region": [...] },                    // one row per volume element
 *   "membraneElements": { "inside": [...], "outside": [...], "region": [...] },   // one row per membrane element
 *   "grids":            { "&lt;domain&gt;": &lt;the /grid answer, as served&gt; },
 *   "elementIndices":   { "&lt;domain&gt;": [...] } }                  // each grid cell's element, from the same mapping
 * </pre>
 * The tables are in the shapes of the field values and mesh design (#2371 §2.2, FM-3), built here from the solver
 * mesh until that design's mappers exist; the grids come from the running {@link FieldViewerServer} over HTTP, so
 * they are exactly what the viewer receives. {@code webapp-viewer/test/js/grid-parity.test.mjs} builds every grid
 * from the tables and compares it element by element; {@code webapp-viewer/test/test_grid_parity.py} runs both.
 *
 * <pre>
 * java -cp &lt;vcell-client test classpath&gt; org.vcell.client.viz.GridGoldenWriter &lt;output dir&gt;
 * </pre>
 */
public final class GridGoldenWriter {

	/** The finite-volume fixtures, by the roles the browser tests give them ({@link FieldViewerFixtureServer}). */
	static final Map<String, String> FIXTURES = new LinkedHashMap<>();
	static {
		FIXTURES.put("fv2d", FieldViewerServerFvTest.SIM_2D);
		FIXTURES.put("fv3d", FieldViewerServerFvTest.SIM_3D);
		FIXTURES.put("fvMembrane3d", FieldViewerServerFvTest.SIM_MEMBRANE_3D);
		FIXTURES.put("fvHybrid", FieldViewerServerFvTest.SIM_HYBRID);
	}

	private GridGoldenWriter() {
	}

	public static void main(String[] args) throws Exception {
		if (args.length != 1) {
			throw new IllegalArgumentException("usage: GridGoldenWriter <output dir>");
		}
		Path out = Files.createDirectories(Path.of(args[0]));
		Path root = Files.createTempDirectory("GridGoldenWriter_");
		try {
			VCDataManager dataManager = FieldViewerServerFvTest.stageFvFixtures(root);
			int port = FieldViewerServer.start();
			if (port < 0) {
				throw new IllegalStateException("the field viewer server did not start");
			}
			Gson gson = new GsonBuilder().disableHtmlEscaping().create();
			for (Map.Entry<String, String> fixture : FIXTURES.entrySet()) {
				JsonObject golden = golden(fixture.getKey(), fixture.getValue(), dataManager, root, port);
				Files.writeString(out.resolve(fixture.getKey() + ".json"), gson.toJson(golden), StandardCharsets.UTF_8);
				System.out.println("wrote " + out.resolve(fixture.getKey() + ".json"));
			}
		} finally {
			FieldViewerServer.stop();
			try (Stream<Path> walk = Files.walk(root)) {
				walk.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
			}
		}
	}

	private static JsonObject golden(String role, String sim, VCDataManager dataManager, Path root, int port) throws Exception {
		VCSimulationDataIdentifier vcdID = FieldViewerServerFvTest.vcdID(sim);
		CartesianMesh mesh = dataManager.getMesh(vcdID);
		SubdomainInfo subdomains = SubdomainInfo.read(
				root.resolve(vcdID.getOwner().getName()).resolve("SimID_" + sim + "_0_.subdomains").toFile());

		JsonObject golden = new JsonObject();
		golden.addProperty("role", role);
		golden.addProperty("sim", sim);
		golden.add("mesh", meshStructure(mesh, subdomains));
		golden.add("volumeElements", volumeElements(mesh));
		golden.add("membraneElements", membraneElements(mesh));

		JsonObject info = get(port, sim, "/info", "");
		JsonObject grids = new JsonObject();
		JsonObject elementIndices = new JsonObject();
		org.vcell.vis.vcell.CartesianMesh visMesh = CartesianMeshBuilder.fromSolverMesh(mesh, subdomains);
		List<String> membraneDomains = subdomains.getMembraneDomainNames();
		for (JsonElement d : info.getAsJsonArray("domains")) {
			String domain = d.getAsString();
			grids.add(domain, get(port, sim, "/grid", "&domain=" + java.net.URLEncoder.encode(domain, StandardCharsets.UTF_8)));
			// the cells' elements, from the mapping FieldViewerServer.grid runs (its Cells.globalIndices)
			VisMesh mapped = new CartesianMeshMapping().fromMeshData(visMesh, domain, !membraneDomains.contains(domain));
			elementIndices.add(domain, globalIndices(mapped));
		}
		golden.add("grids", grids);
		golden.add("elementIndices", elementIndices);
		return golden;
	}

	/** #2371's {@code Mesh}: size, origin, extent, and the regions with their subdomain and membrane names. */
	private static JsonObject meshStructure(CartesianMesh mesh, SubdomainInfo subdomains) throws Exception {
		JsonObject m = new JsonObject();
		m.addProperty("dimension", mesh.getGeometryDimension());
		m.add("size", ints(mesh.getISize().getX(), mesh.getISize().getY(), mesh.getISize().getZ()));
		m.add("origin", doubles(mesh.getOrigin().getX(), mesh.getOrigin().getY(), mesh.getOrigin().getZ()));
		m.add("extent", doubles(mesh.getExtent().getX(), mesh.getExtent().getY(), mesh.getExtent().getZ()));

		Map<Integer, Integer> regionSubvolume = new TreeMap<>(mesh.getVolumeRegionMapSubvolume());
		JsonArray volumeRegions = new JsonArray();
		for (Map.Entry<Integer, Integer> e : regionSubvolume.entrySet()) {
			JsonObject r = new JsonObject();
			r.addProperty("index", e.getKey());
			r.addProperty("subdomain", subdomains.getCompartmentSubdomainName(e.getValue()));
			volumeRegions.add(r);
		}
		m.add("volumeRegions", volumeRegions);

		// a membrane region's inside and outside volume regions, as its elements have them; its membrane is the
		// math's membrane between those two compartments
		Map<Integer, int[]> sides = new TreeMap<>();
		MembraneElement[] elements = membraneElementArray(mesh);
		for (MembraneElement me : elements) {
			sides.putIfAbsent(mesh.getMembraneRegionIndex(me.getMembraneIndex()), new int[] {
					mesh.getVolumeRegionIndex(me.getInsideVolumeIndex()), mesh.getVolumeRegionIndex(me.getOutsideVolumeIndex()) });
		}
		JsonArray membraneRegions = new JsonArray();
		for (Map.Entry<Integer, int[]> e : sides.entrySet()) {
			JsonObject r = new JsonObject();
			r.addProperty("index", e.getKey());
			r.addProperty("membrane", subdomains.getMembraneSubdomainName(
					regionSubvolume.get(e.getValue()[0]), regionSubvolume.get(e.getValue()[1])));
			r.addProperty("insideVolumeRegion", e.getValue()[0]);
			r.addProperty("outsideVolumeRegion", e.getValue()[1]);
			membraneRegions.add(r);
		}
		m.add("membraneRegions", membraneRegions);
		return m;
	}

	private static JsonObject volumeElements(CartesianMesh mesh) {
		JsonArray region = new JsonArray();
		for (int v = 0; v < mesh.getNumVolumeElements(); v++) {
			region.add(mesh.getVolumeRegionIndex(v));
		}
		JsonObject t = new JsonObject();
		t.add("region", region);
		return t;
	}

	/** One row per membrane element, in element-index order (the row number is the element index, #2371 §2.2). */
	private static JsonObject membraneElements(CartesianMesh mesh) {
		JsonArray inside = new JsonArray();
		JsonArray outside = new JsonArray();
		JsonArray region = new JsonArray();
		MembraneElement[] elements = membraneElementArray(mesh);
		for (int m = 0; m < elements.length; m++) {
			if (elements[m].getMembraneIndex() != m) {
				throw new IllegalStateException("membrane element " + m + " has index " + elements[m].getMembraneIndex());
			}
			inside.add(elements[m].getInsideVolumeIndex());
			outside.add(elements[m].getOutsideVolumeIndex());
			region.add(mesh.getMembraneRegionIndex(m));
		}
		JsonObject t = new JsonObject();
		t.add("inside", inside);
		t.add("outside", outside);
		t.add("region", region);
		return t;
	}

	private static MembraneElement[] membraneElementArray(CartesianMesh mesh) {
		MembraneElement[] elements = mesh.getMembraneElements();
		return elements == null ? new MembraneElement[0] : elements;
	}

	private static JsonArray globalIndices(VisMesh visMesh) {
		List<Integer> out = new ArrayList<>();
		if (visMesh.getVisVoxels() != null && !visMesh.getVisVoxels().isEmpty()) {
			visMesh.getVisVoxels().forEach(c -> out.add(c.getFiniteVolumeIndex().getGlobalIndex()));
		} else if (visMesh.getPolygons() != null && !visMesh.getPolygons().isEmpty()) {
			visMesh.getPolygons().forEach(c -> out.add(c.getFiniteVolumeIndex().getGlobalIndex()));
		} else if (visMesh.getVisLines() != null) {
			visMesh.getVisLines().forEach(c -> out.add(c.getFiniteVolumeIndex().getGlobalIndex()));
		}
		JsonArray a = new JsonArray();
		out.forEach(a::add);
		return a;
	}

	private static JsonArray ints(int... values) {
		JsonArray a = new JsonArray();
		for (int v : values) {
			a.add(v);
		}
		return a;
	}

	private static JsonArray doubles(double... values) {
		JsonArray a = new JsonArray();
		for (double v : values) {
			a.add(v);
		}
		return a;
	}

	private static JsonObject get(int port, String sim, String path, String query) throws Exception {
		HttpResponse<String> r = HttpClient.newHttpClient().send(ViewerRequests.newBuilder(
				URI.create("http://127.0.0.1:" + port + path + "?sim=" + sim + "&job=0" + query)).build(),
				HttpResponse.BodyHandlers.ofString());
		if (r.statusCode() != 200) {
			throw new IllegalStateException(path + query + " answered " + r.statusCode() + ": " + r.body());
		}
		return JsonParser.parseString(r.body()).getAsJsonObject();
	}
}

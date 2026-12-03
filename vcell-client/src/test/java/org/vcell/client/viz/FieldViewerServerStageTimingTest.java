package org.vcell.client.viz;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * {@code /field} and {@code /grid} time their stages through {@link StageTimer}, as {@code /kymograph} does: the desktop
 * path's timing that docs/api-v2-field-values-mesh-design.md §7.4 item 2 compares with v2 (stages: source, domain,
 * times, variable, mesh, field, encode).
 * <p>
 * The lines are read through {@link StageTimer#listener}, not by capturing Log4j: the Fast group runs test classes in
 * parallel, and other classes reconfigure the shared logging configuration (levels, appenders) while this one runs,
 * which left a captured log empty on CI.
 */
@Tag("Fast")
@ResourceLock("fieldViewerServer")   // the one static server, and StageTimer.listener, which only its requests feed
public class FieldViewerServerStageTimingTest {

	@Test
	public void fieldAndGridLogTheirStages(@TempDir Path root) throws Exception {
		List<String> lines = Collections.synchronizedList(new ArrayList<>());
		StageTimer.listener = lines::add;
		try {
			int port = FieldViewerServerFvTest.registerFvFixtures(root);
			String sim = FieldViewerServerFvTest.SIM_2D;
			Assertions.assertEquals(200, get(port, "/grid?sim=" + sim + "&job=0&domain=Cyt").statusCode());
			Assertions.assertEquals(200, get(port, "/field?sim=" + sim + "&job=0&domain=Cyt&var=Dex&time=2.0").statusCode());
		} finally {
			StageTimer.listener = null;
			FieldViewerServer.stop();
		}
		String grid = single(lines, "grid sim=" + FieldViewerServerFvTest.SIM_2D);
		Assertions.assertTrue(grid.matches("grid sim=597714292 job=0 domain=Cyt total \\d+ ms: source \\d+ ms, domain \\d+ ms, "
				+ "mesh \\d+ ms, encode \\d+ ms \\(\\d+ points, \\d+ cells, \\d+ chars\\)"), grid);
		String field = single(lines, "field sim=" + FieldViewerServerFvTest.SIM_2D);
		Assertions.assertTrue(field.matches("field sim=597714292 job=0 domain=Cyt var=Dex time=2.0 total \\d+ ms: source \\d+ ms, "
				+ "domain \\d+ ms, times \\d+ ms, variable \\d+ ms, mesh \\d+ ms, field \\d+ ms, encode \\d+ ms "
				+ "\\(\\d+ values of 225, \\d+ chars\\)"), field);
	}

	private static HttpResponse<String> get(int port, String pathAndQuery) throws Exception {
		return HttpClient.newHttpClient().send(ViewerRequests.newBuilder(URI.create("http://127.0.0.1:" + port + pathAndQuery)).build(),
				HttpResponse.BodyHandlers.ofString());
	}

	private static String single(List<String> lines, String prefix) {
		List<String> found = new ArrayList<>();
		synchronized (lines) {
			for (String m : lines) if (m.startsWith(prefix)) found.add(m);
		}
		Assertions.assertEquals(1, found.size(), "lines starting " + prefix + ": " + found);
		return found.get(0);
	}
}

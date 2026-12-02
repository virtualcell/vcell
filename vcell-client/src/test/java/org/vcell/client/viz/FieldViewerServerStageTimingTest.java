package org.vcell.client.viz;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configurator;
import org.apache.logging.log4j.core.config.Property;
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
 * {@code /field} and {@code /grid} log their stages through {@link StageTimer}, as {@code /kymograph} does: the desktop
 * path's timing that docs/api-v2-field-values-mesh-design.md §7.4 item 2 compares with v2 (stages: source, domain,
 * times, variable, mesh, field, encode).
 */
@Tag("Fast")
@ResourceLock("fieldViewerServer")
public class FieldViewerServerStageTimingTest {

	@Test
	public void fieldAndGridLogTheirStages(@TempDir Path root) throws Exception {
		Capture capture = Capture.attach();
		try {
			int port = FieldViewerServerFvTest.registerFvFixtures(root);
			String sim = FieldViewerServerFvTest.SIM_2D;
			Assertions.assertEquals(200, get(port, "/grid?sim=" + sim + "&job=0&domain=Cyt").statusCode());
			Assertions.assertEquals(200, get(port, "/field?sim=" + sim + "&job=0&domain=Cyt&var=Dex&time=2.0").statusCode());
		} finally {
			FieldViewerServer.stop();
			capture.detach();
		}
		String grid = capture.single("grid sim=" + FieldViewerServerFvTest.SIM_2D);
		Assertions.assertTrue(grid.matches("grid sim=597714292 job=0 domain=Cyt total \\d+ ms: source \\d+ ms, domain \\d+ ms, "
				+ "mesh \\d+ ms, encode \\d+ ms \\(\\d+ points, \\d+ cells, \\d+ chars\\)"), grid);
		String field = capture.single("field sim=" + FieldViewerServerFvTest.SIM_2D);
		Assertions.assertTrue(field.matches("field sim=597714292 job=0 domain=Cyt var=Dex time=2.0 total \\d+ ms: source \\d+ ms, "
				+ "domain \\d+ ms, times \\d+ ms, variable \\d+ ms, mesh \\d+ ms, field \\d+ ms, encode \\d+ ms "
				+ "\\(\\d+ values of 225, \\d+ chars\\)"), field);
	}

	private static HttpResponse<String> get(int port, String pathAndQuery) throws Exception {
		return HttpClient.newHttpClient().send(ViewerRequests.newBuilder(URI.create("http://127.0.0.1:" + port + pathAndQuery)).build(),
				HttpResponse.BodyHandlers.ofString());
	}

	/** The field viewer's log events at debug level (the requests run on the server's threads, not the test's). */
	private static final class Capture extends AbstractAppender {
		private final List<String> messages = Collections.synchronizedList(new ArrayList<>());
		private final Logger logger;
		private final Level previousLevel;

		private Capture(Logger logger) {
			super("field-viewer-stage-capture", null, null, true, Property.EMPTY_ARRAY);
			this.logger = logger;
			this.previousLevel = logger.getLevel();
		}

		static Capture attach() {
			LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
			Logger logger = ctx.getLogger(FieldViewerServer.class.getName());
			Capture c = new Capture(logger);
			c.start();
			logger.addAppender(c);
			// Configurator, not logger.setLevel(): the server holds its own Logger instance of the same name
			Configurator.setLevel(FieldViewerServer.class.getName(), Level.DEBUG);
			return c;
		}

		void detach() {
			logger.removeAppender(this);
			Configurator.setLevel(logger.getName(), previousLevel);
			stop();
		}

		/** StageTimer's warn-level prefix for a request over {@link StageTimer#SLOW_MILLIS}; the debug line has none. */
		static final String SLOW_PREFIX = "slow field viewer request: ";

		@Override
		public void append(LogEvent event) {
			String m = event.getMessage().getFormattedMessage();
			// a slow CI runner may cross the 5 s threshold: the same line then arrives at warn level with the prefix
			messages.add(m.startsWith(SLOW_PREFIX) ? m.substring(SLOW_PREFIX.length()) : m);
		}

		String single(String prefix) {
			List<String> found = new ArrayList<>();
			synchronized (messages) {
				for (String m : messages) if (m.startsWith(prefix)) found.add(m);
			}
			Assertions.assertEquals(1, found.size(), "log lines starting " + prefix + ": " + found);
			return found.get(0);
		}
	}
}

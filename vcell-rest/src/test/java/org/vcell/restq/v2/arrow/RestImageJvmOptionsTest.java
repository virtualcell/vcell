package org.vcell.restq.v2.arrow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The rest image's JVM options let Arrow run (docs/api-v2-field-values-mesh-design.md FM-16; style guide §2.5 rule 5):
 * {@code JAVA_DEFAULT_OPTS} in {@code src/main/docker/Dockerfile.jvm} is read from the file, and a JVM started with
 * exactly those options (as the image's entrypoint does) writes and reads an Arrow stream. Negative control: the same
 * options without {@code --add-opens} fail, so the probe really depends on the option, and fail catchably:
 * {@code ArrowStream.available()} answers false rather than throwing, so the desktop can fall back to JSON.
 *
 * <p>Deployments set {@code JAVA_OPTS} (vcell-fluxcd's rest.yaml), not {@code JAVA_DEFAULT_OPTS}, so the option belongs
 * in the latter.
 */
@Tag("Fast")
public class RestImageJvmOptionsTest {

    static final String ADD_OPENS = "--add-opens=java.base/java.nio=ALL-UNNAMED";
    private static final Path DOCKERFILE = Path.of("src", "main", "docker", "Dockerfile.jvm");

    /** The value of {@code ENV JAVA_DEFAULT_OPTS="…"}, continuation lines joined, split into options. */
    static List<String> javaDefaultOpts() throws IOException {
        String text = Files.readString(DOCKERFILE, StandardCharsets.UTF_8).replace("\\\n", " ");
        Matcher m = Pattern.compile("^ENV JAVA_DEFAULT_OPTS=\"([^\"]*)\"", Pattern.MULTILINE).matcher(text);
        assertTrue(m.find(), "no ENV JAVA_DEFAULT_OPTS in " + DOCKERFILE);
        return Arrays.stream(m.group(1).trim().split("\\s+")).filter(s -> !s.isEmpty()).toList();
    }

    private static Process probe(List<String> options) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.addAll(options);
        command.add("-cp");
        // surefire's own record of the test classpath: java.class.path can be rewritten once a @QuarkusTest has run
        command.add(System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")));
        command.add(ArrowJvmProbe.class.getName());
        return new ProcessBuilder(command).redirectErrorStream(true).start();
    }

    private static String run(Process p) throws Exception {
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(p.waitFor(60, TimeUnit.SECONDS), "probe did not finish");
        return output;
    }

    @Test
    public void theImageOpensJavaNioForArrow() throws IOException {
        assertTrue(javaDefaultOpts().contains(ADD_OPENS), "JAVA_DEFAULT_OPTS lacks " + ADD_OPENS + ": " + javaDefaultOpts());
    }

    @Test
    public void aJvmWithTheImagesOptionsRunsArrow() throws Exception {
        Process p = probe(javaDefaultOpts());
        String output = run(p);
        assertEquals(0, p.exitValue(), output);
        assertTrue(output.contains("available=true") && output.contains("arrow ok"), output);
    }

    @Test
    public void negativeControlWithoutAddOpensArrowFails() throws Exception {
        List<String> without = new ArrayList<>(javaDefaultOpts());
        assertTrue(without.remove(ADD_OPENS));
        Process p = probe(without);
        String output = run(p);
        assertNotEquals(0, p.exitValue(), "Arrow ran without " + ADD_OPENS + "; the probe no longer tests it: " + output);
        // and the failure is catchable: ArrowStream.available() answers false instead of throwing (lazy allocator)
        assertEquals(3, p.exitValue(), output);
        assertTrue(output.contains("available=false"), output);
    }
}

package org.vcell.admin.cli.sim.reclaim;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.admin.cli.sim.ResultSetCrawler;
import org.vcell.admin.cli.sim.ResultSetCrawlerCommand;
import picocli.CommandLine;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** The two legacy deleters refuse to delete, before touching the database or storage. */
@Tag("Fast")
public class LegacyDeletersRefuseTest {

    @TempDir
    Path tmp;

    @Test
    public void resultSetCrawler_removeIsRefused() {
        PrintStream err = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try {
            int exit = new CommandLine(new ResultSetCrawlerCommand()).execute("--remove", "-o", tmp.toString());
            Assertions.assertEquals(2, exit);
        } finally {
            System.setErr(err);
        }
        Assertions.assertTrue(captured.toString(StandardCharsets.UTF_8).contains("result-set-reclaim"), captured.toString(StandardCharsets.UTF_8));
    }

    @Test
    public void resultSetCrawler_runWithDelete_throwsBeforeAnyDatabaseCall() {
        // null database handles: the refusal must come first
        ResultSetCrawler crawler = new ResultSetCrawler(null, null);
        Assertions.assertThrows(UnsupportedOperationException.class,
                () -> crawler.run(tmp.toFile(), false, "alice", null));
    }

    @Test
    public void reclaimCommand_quarantineWithoutList_refusedBeforeDatabase() {
        int exit = new CommandLine(new ResultSetReclaimCommand()).execute("quarantine", "--primary-root", tmp.toString(),
                "--secondary-root", tmp.toString(), "-o", tmp.toString(), "--user", "alice", "--confirm");
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, exit);
    }
}

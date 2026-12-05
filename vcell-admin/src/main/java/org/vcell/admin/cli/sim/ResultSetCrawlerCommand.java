package org.vcell.admin.cli.sim;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.vcell.admin.cli.CLIDatabaseService;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.io.File;
import java.util.concurrent.Callable;

@Command(name = "result-set-crawler", description = "scan simdata files which are unreachable (report only; "
        + "--remove is refused: use result-set-reclaim)")
public class ResultSetCrawlerCommand implements Callable<Integer> {

    /** Why {@code --remove} is refused: docs/ops/result-set-crawler-safety-audit.md. */
    public static final String REMOVE_REFUSED = "result-set-crawler --remove is disabled: it misparses old-style names "
            + "and would delete live data, follows symlinked .fenics bundles, and has no sanity gate "
            + "(docs/ops/result-set-crawler-safety-audit.md). Use 'vcell-su result-set-reclaim' instead "
            + "(docs/ops/result-set-reclaim.md).";

    private final static Logger logger = LogManager.getLogger(ResultSetCrawlerCommand.class);

    @Option(names = {"--debug"}, description = "full application debug mode")
    private boolean bDebug = false;

    @Option(names = {"-u", "--username"}, description = "username to scan")
    private String username = null;

    @Option(names = {"--start-username"}, description = "continue scanning from this username in alphabetical order")
    private String startUsername = null;

    @Option(names = { "-o", "--outputDir"}, description = "directory where scan results are stored (default is current directory)", required = false)
    private File outputDir;

    @Option(names = {"--remove"}, description = "REFUSED: use result-set-reclaim")
    private boolean bRemove = false;

    @Option(names = {"-h", "--help"}, description = "show this help message and exit", usageHelp = true)
    private boolean help;

    public Integer call() {
        if (bRemove) {
            System.err.println(REMOVE_REFUSED);
            return 2;
        }
        Level logLevel = bDebug ? Level.DEBUG : logger.getLevel(); 
        
        LoggerContext config = (LoggerContext)(LogManager.getContext(false));
        config.getConfiguration().getLoggerConfig(LogManager.getLogger("org.vcell").getName()).setLevel(logLevel);
        config.getConfiguration().getLoggerConfig(LogManager.getLogger("cbit").getName()).setLevel(logLevel);
        config.updateLoggers();

        try {
            try (CLIDatabaseService cliDatabaseService = new CLIDatabaseService()) {
                if (outputDir == null) {
                    outputDir = new File(".");
                } else if (!outputDir.exists()) {
                    throw new RuntimeException("Output directory doesn't exist!");
                }
                ResultSetCrawler resultSetCrawler = cliDatabaseService.getResultSetCrawler();
                resultSetCrawler.run(outputDir, true, username, startUsername);
            } catch (RuntimeException e) {
                e.printStackTrace(System.err);
            }
            return 0;
        } catch (Exception e) {
            e.printStackTrace();
            throw new RuntimeException(e.getMessage());
        }
    }
}

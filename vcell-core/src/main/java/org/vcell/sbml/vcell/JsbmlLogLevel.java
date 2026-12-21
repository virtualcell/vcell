package org.vcell.sbml.vcell;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.sbml.jsbml.ASTNode;

/**
 * Sets JSBML's {@link ASTNode} logger to WARN: its debug logging causes runtime errors in JSBML ({@link SBMLExporter}).
 *
 * <p>That needs log4j-core's configuration API. Where log4j-core is not the logging backend (vcell-rest logs through
 * jboss-logmanager and excludes log4j-core, so {@code SBMLExporter} could not even be initialized there, #2658) this does
 * nothing: that backend's own configuration sets the level. The log4j-core calls are in {@link Log4jCore}, so a missing
 * log4j-core is an error inside the guarded call and never while loading {@code SBMLExporter}.
 */
final class JsbmlLogLevel {

	private JsbmlLogLevel() {
	}

	/** Set once log4j-core is found missing or not in use, so the failure is not raised again for every expression. */
	private static volatile boolean unavailable = false;

	static void quietAstNode() {
		if (unavailable) {
			return;
		}
		try {
			Log4jCore.quietAstNode();
		} catch (LinkageError | ClassCastException e) {
			// log4j-core absent, or not the LogManager's backend: nothing to set here, now or later
			unavailable = true;
		}
	}

	private static final class Log4jCore {
		static void quietAstNode() {
			LoggerContext context = (LoggerContext) LogManager.getContext(false);
			Configuration config = context.getConfiguration();
			Logger logger = LogManager.getLogger(ASTNode.class);
			LoggerConfig loggerConfig = config.getLoggerConfig(logger.getName());
			// If this logger doesn't have its own config, create one
			if (!loggerConfig.getName().equals(logger.getName())) {
				loggerConfig = new LoggerConfig(logger.getName(), Level.WARN, true);
				config.addLogger(logger.getName(), loggerConfig);
			} else {
				loggerConfig.setLevel(Level.WARN);
			}
			context.updateLoggers();
		}
	}
}

package io.farfrontier.palemirror.internal.frontier.v3;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.Configurator;

/** NeoForge's verbose root enables library guards even when an appender drops
 * their messages. Drools TRACE eagerly renders the entire inserted fact, and
 * Pekko DEBUG renders persistence messages; private SQL/network libraries also
 * render parameters and protocol traffic. Give runtime dependencies quiet
 * defaults; explicit namespace/ancestor settings remain operator-owned. */
final class FrontierV3LibraryLogging {
    private FrontierV3LibraryLogging() { }

    static void configure() {
        var context = (LoggerContext) LogManager.getContext(false);
        var configuration = context.getConfiguration();
        for (var namespace : new String[] { "org.drools", "org.apache.pekko",
                "io.farfrontier.palemirror.internal.thirdparty" }) {
            if (configuration.getLoggerConfig(namespace) == configuration.getRootLogger()
                    && configuration.getRootLogger().getLevel().isLessSpecificThan(Level.INFO))
                Configurator.setLevel(namespace, Level.INFO);
        }
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_LIBRARY_LOGGING droolsTrace={} pekkoDebug={} postgresDebug={}",
                org.slf4j.LoggerFactory.getLogger("org.drools.core.reteoo.EntryPointNode").isTraceEnabled(),
                org.slf4j.LoggerFactory.getLogger("org.apache.pekko.persistence.typed.internal.EventSourcedBehaviorImpl").isDebugEnabled(),
                org.slf4j.LoggerFactory.getLogger("io.farfrontier.palemirror.internal.thirdparty.r2dbc.postgresql.PARAM").isDebugEnabled());
    }
}

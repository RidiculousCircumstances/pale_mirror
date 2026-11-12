package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.persistence.typed.javadsl.EventSourcedBehavior;

/** Library defaults for a local actor system under NeoForge's separate library/mod layers. */
public final class PersistentOwnerRuntimeConfig {
    private PersistentOwnerRuntimeConfig() { }
    public static Config defaults(ClassLoader modLoader) {
        try {
            var deliveryLoader = Class.forName("org.apache.pekko.cluster.typed.internal.delivery.ReliableDeliverySerializer", false, modLoader).getClassLoader();
            var pluginLoader = Class.forName("org.apache.pekko.persistence.r2dbc.journal.R2dbcJournal", false, modLoader).getClassLoader();
            var defaults = ConfigFactory.defaultReference(org.apache.pekko.actor.ActorSystem.class.getClassLoader())
                    .withFallback(ConfigFactory.defaultReference(ActorSystem.class.getClassLoader()))
                    .withFallback(ConfigFactory.defaultReference(EventSourcedBehavior.class.getClassLoader()))
                    .withFallback(ConfigFactory.defaultReference(deliveryLoader))
                    .withFallback(ConfigFactory.defaultReference(pluginLoader))
                    .withFallback(ConfigFactory.defaultReference(modLoader));
            // Local provider: packaging the official serializer and its library
            // closure does not enable a cluster or create one thread per actor.
            // A recovered local database must be probed promptly. The inherited
            // snapshot-store default holds its breaker open for60s, even after
            // PostgreSQL returns; ordinary body observation then stays stale.
            // Keep the library's breaker, failure threshold and actor backoff.
            // Explicit installation configuration may override these defaults.
            return ConfigFactory.parseString("""
                    pekko.actor.provider = local
                    pekko.persistence.r2dbc.journal.circuit-breaker.reset-timeout = 2s
                    pekko.persistence.r2dbc.snapshot.circuit-breaker.reset-timeout = 2s
                    """).withFallback(defaults);
        } catch (ClassNotFoundException missing) { throw new IllegalStateException("persistent owner runtime library is unavailable", missing); }
    }
}

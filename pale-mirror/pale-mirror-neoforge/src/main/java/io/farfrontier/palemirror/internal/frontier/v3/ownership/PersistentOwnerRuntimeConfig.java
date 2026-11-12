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
            return ConfigFactory.parseString("pekko.actor.provider = local").withFallback(defaults);
        } catch (ClassNotFoundException missing) { throw new IllegalStateException("persistent owner runtime library is unavailable", missing); }
    }
}

package io.github.pedropietro.nabuchat.config;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** Settings of the chat app, under {@code nabu-chat.*}. */
@ConfigMapping(prefix = "nabu-chat")
public interface ChatConfig {

    /** Nickname shown next to this node's messages until the user picks another. */
    Optional<String> nickname();

    Identity identity();

    Discovery discovery();

    interface Identity {

        /**
         * Keep the node's key in a file so the Peer ID survives restarts. Read by
         * {@link io.github.pedropietro.nabuchat.identity.IdentityConfigSourceFactory}.
         */
        @WithDefault("true")
        boolean persist();

        /** Key file; defaults to {@code ~/.nabu-chat/identity.key}. */
        Optional<String> file();
    }

    interface Discovery {

        /** Multiaddrs, each ending in {@code /p2p/<peer id>}, to dial at startup. */
        Optional<List<String>> peers();

        /**
         * Base URLs of other nabu-chat nodes, such as {@code http://node-a:8080}, to join at startup.
         * Their addresses are read from {@code /api/node}, so their Peer IDs need not be known ahead,
         * which suits containers started together.
         */
        Optional<List<String>> nodes();

        /**
         * Addresses other nodes should dial, such as {@code /ip4/203.0.113.7/tcp/4001} for a public IP
         * with the swarm port forwarded. Shown in the UI and announced in the DHT before the local
         * addresses.
         */
        Optional<List<String>> announce();

        /** How long to keep trying to reach each node in {@link #nodes()} at startup. */
        @WithDefault("2m")
        Duration nodesTimeout();

        Dht dht();

        interface Dht {

            /** Announce this node in the IPFS DHT and look for other chat nodes there. */
            @WithDefault("true")
            boolean enabled();

            /** Time between two announcements and lookups. */
            @WithDefault("1m")
            Duration interval();

            /** Most chat nodes to ask the DHT for in one lookup. */
            @WithDefault("20")
            int maxPeers();
        }
    }
}

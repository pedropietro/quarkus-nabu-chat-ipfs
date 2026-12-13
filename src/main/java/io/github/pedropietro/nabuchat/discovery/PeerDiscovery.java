package io.github.pedropietro.nabuchat.discovery;

import io.github.pedropietro.nabuchat.chat.ChatService;
import io.github.pedropietro.nabuchat.config.ChatConfig;
import io.libp2p.core.Host;
import io.libp2p.core.PeerId;
import io.libp2p.core.multiformats.Multiaddr;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import org.jboss.logging.Logger;
import org.peergos.EmbeddedIpfs;
import org.peergos.PeerAddresses;

/**
 * Finds other chat nodes.
 *
 * <ul>
 * <li><b>Manual</b>: dial a multiaddr someone shared, through {@link #connect(String)} or
 * {@code nabu-chat.discovery.peers} at startup.</li>
 * <li><b>DHT</b>: every node announces itself as a provider of {@link Rendezvous#CID} in the IPFS
 * DHT and dials the other providers it finds. The lookup walks the DHT towards the peers closest to
 * that key, which is where the announcements are kept.</li>
 * </ul>
 */
@ApplicationScoped
public class PeerDiscovery {

    private static final Logger LOG = Logger.getLogger(PeerDiscovery.class);
    private static final long DIAL_TIMEOUT_SECONDS = 15;

    @Inject
    EmbeddedIpfs ipfs;

    @Inject
    ChatService chat;

    @Inject
    ChatConfig config;

    void dialConfiguredPeers(@Observes StartupEvent event) {
        for (String address : config.discovery().peers().orElse(List.of())) {
            connect(address).whenComplete((peer, failure) -> {
                if (failure != null) {
                    LOG.warnf("Could not reach configured peer %s: %s", address, failure.getMessage());
                }
            });
        }
    }

    /**
     * Connects to a peer by multiaddr and invites it to the room.
     *
     * @param multiaddr address ending in {@code /p2p/<peer id>}
     * @return the peer's Peer ID once connected
     * @throws IllegalArgumentException if the address cannot be parsed or has no Peer ID
     */
    public CompletionStage<String> connect(String multiaddr) {
        Multiaddr address;
        PeerId peer;
        try {
            address = Multiaddr.fromString(multiaddr.strip());
            peer = address.getPeerId();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Multiaddr inválido: " + multiaddr, e);
        }
        if (peer == null) {
            throw new IllegalArgumentException("O multiaddr precisa terminar em /p2p/<peer id>: " + multiaddr);
        }
        if (peer.equals(ipfs.node.getPeerId())) {
            throw new IllegalArgumentException("Esse é o endereço deste próprio nó");
        }
        return dial(peer, address)
                .handle((connected, failure) -> {
                    if (failure != null) {
                        throw new PeerUnreachableException(multiaddr, failure);
                    }
                    return connected.toBase58();
                });
    }

    private CompletableFuture<PeerId> dial(PeerId peer, Multiaddr... addresses) {
        Host host = ipfs.node;
        return host.getNetwork().connect(peer, addresses)
                .orTimeout(DIAL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .thenApply(connection -> {
                    chat.greet(peer);
                    return peer;
                });
    }

    @Scheduled(every = "${nabu-chat.discovery.dht.interval}", delayed = "5s",
            concurrentExecution = Scheduled.ConcurrentExecution.SKIP,
            skipExecutionIf = DhtDisabled.class)
    void scheduledDhtDiscovery() {
        discoverViaDht();
    }

    /**
     * Announces this node at the rendezvous key and dials the chat nodes found there.
     *
     * @return how many new peers were dialled
     */
    public int discoverViaDht() {
        Host host = ipfs.node;
        try {
            ipfs.dht.provideBlock(Rendezvous.CID, host, PeerAddresses.fromHost(host))
                    .get(60, TimeUnit.SECONDS);
        } catch (Exception e) {
            LOG.debugf("Could not announce this node in the DHT: %s", e.getMessage());
        }
        List<PeerAddresses> providers;
        try {
            providers = ipfs.dht.findProviders(Rendezvous.CID, host, config.discovery().dht().maxPeers())
                    .get(60, TimeUnit.SECONDS);
        } catch (Exception e) {
            LOG.debugf("DHT lookup for chat nodes failed: %s", e.getMessage());
            return 0;
        }
        int dialled = 0;
        for (PeerAddresses provider : providers) {
            PeerId peer = PeerId.fromBase58(provider.peerId.toBase58());
            if (peer.equals(host.getPeerId()) || chat.roomPeers().contains(peer.toBase58())
                    || provider.addresses.isEmpty()) {
                continue;
            }
            dialled++;
            dial(peer, provider.addresses.toArray(Multiaddr[]::new)).whenComplete((ok, failure) -> {
                if (failure != null) {
                    LOG.debugf("Could not dial chat node %s found in the DHT: %s", peer, failure.getMessage());
                }
            });
        }
        return dialled;
    }

    /** Skips the scheduled DHT discovery when {@code nabu-chat.discovery.dht.enabled=false}. */
    @ApplicationScoped
    public static class DhtDisabled implements Scheduled.SkipPredicate {

        @Inject
        ChatConfig config;

        @Override
        public boolean test(io.quarkus.scheduler.ScheduledExecution execution) {
            return !config.discovery().dht().enabled();
        }
    }
}

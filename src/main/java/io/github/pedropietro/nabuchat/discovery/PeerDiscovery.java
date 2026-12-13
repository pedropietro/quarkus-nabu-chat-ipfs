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
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import org.jboss.logging.Logger;
import io.ipfs.multihash.Multihash;
import org.peergos.EmbeddedIpfs;
import org.peergos.PeerAddresses;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Finds other chat nodes.
 *
 * <ul>
 * <li><b>Manual</b>: dial a multiaddr someone shared, through {@link #connect(String)} or
 * {@code nabu-chat.discovery.peers} at startup.</li>
 * <li><b>Known nodes</b>: read the addresses of another node from its HTTP API
 * ({@code nabu-chat.discovery.nodes}) and dial them, for nodes started together.</li>
 * <li><b>DHT</b>: every node announces itself as a provider of {@link Rendezvous#CID} in the IPFS
 * DHT and dials the other providers it finds. The lookup walks the DHT towards the peers closest to
 * that key, which is where the announcements are kept.</li>
 * </ul>
 */
@ApplicationScoped
public class PeerDiscovery {

    private static final Logger LOG = Logger.getLogger(PeerDiscovery.class);
    private static final long DIAL_TIMEOUT_SECONDS = 15;
    private static final Duration RETRY_DELAY = Duration.ofSeconds(3);

    private final JsonMapper json = JsonMapper.builder().build();

    @Inject
    EmbeddedIpfs ipfs;

    @Inject
    ChatService chat;

    @Inject
    ChatConfig config;

    @Inject
    NodeAddresses addresses;

    void dialConfiguredPeers(@Observes StartupEvent event) {
        for (String address : config.discovery().peers().orElse(List.of())) {
            connect(address).whenComplete((peer, failure) -> {
                if (failure != null) {
                    LOG.warnf("Could not reach configured peer %s: %s", address, failure.getMessage());
                }
            });
        }
    }

    void joinConfiguredNodes(@Observes StartupEvent event) {
        for (String url : config.discovery().nodes().orElse(List.of())) {
            Thread.ofVirtual().name("nabu-chat-join-" + url).start(() -> {
                long deadline = System.nanoTime() + config.discovery().nodesTimeout().toNanos();
                while (true) {
                    try {
                        String peer = joinNode(url);
                        LOG.infof("Joined node %s (%s)", url, peer);
                        return;
                    } catch (Exception e) {
                        if (System.nanoTime() > deadline) {
                            LOG.warnf("Could not join node %s: %s", url, e.getMessage());
                            return;
                        }
                        LOG.debugf("Node %s not reachable yet: %s", url, e.getMessage());
                    }
                    try {
                        Thread.sleep(RETRY_DELAY);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            });
        }
    }

    /**
     * Reads another node's addresses from its HTTP API ({@code GET <baseUrl>/api/node}) and connects
     * to the first one that answers. Blocks until connected.
     *
     * @param baseUrl the node's base URL, such as {@code http://node-a:8080}
     * @return the node's Peer ID
     * @throws IOException if the node cannot be read or none of its addresses can be dialled
     */
    public String joinNode(String baseUrl) throws IOException, InterruptedException {
        URI uri = URI.create(baseUrl.replaceAll("/+$", "") + "/api/node");
        JsonNode node;
        // Nodes are usually on the same network, so do not route through a system HTTP proxy.
        try (HttpClient client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
                .connectTimeout(Duration.ofSeconds(5)).build()) {
            HttpResponse<String> response = client.send(
                    HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IOException(uri + " answered HTTP " + response.statusCode());
            }
            node = json.readTree(response.body());
        }
        IOException failure = new IOException(uri + " lists no reachable address");
        for (JsonNode address : node.path("addresses")) {
            try {
                return connect(address.asString()).toCompletableFuture().join();
            } catch (RuntimeException e) {
                failure.addSuppressed(e);
            }
        }
        throw failure;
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
     * Announces this node in the DHT as a provider of {@link Rendezvous#CID}, with the addresses
     * other nodes can dial. Not {@code PeerAddresses.fromHost}: that carries the wildcard listen
     * address, which nobody can dial.
     */
    public void announce() throws Exception {
        Host host = ipfs.node;
        PeerAddresses self = new PeerAddresses(Multihash.deserialize(host.getPeerId().getBytes()),
                addresses.announced());
        ipfs.dht.provideBlock(Rendezvous.CID, host, self).get(60, TimeUnit.SECONDS);
    }

    /**
     * Announces this node at the rendezvous key and dials the chat nodes found there.
     *
     * @return how many new peers were dialled
     */
    public int discoverViaDht() {
        Host host = ipfs.node;
        try {
            announce();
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

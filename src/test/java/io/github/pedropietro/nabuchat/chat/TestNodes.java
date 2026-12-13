package io.github.pedropietro.nabuchat.chat;

import io.ipfs.multiaddr.MultiAddress;
import io.libp2p.core.crypto.PrivKey;
import io.libp2p.core.multiformats.Multiaddr;
import io.libp2p.crypto.keys.Ed25519Kt;
import io.libp2p.core.PeerId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.peergos.EmbeddedIpfs;
import org.peergos.blockstore.RamBlockstore;
import org.peergos.config.IdentitySection;
import org.peergos.protocol.dht.RamRecordStore;

/** Starts standalone Nabu nodes on loopback for tests, without Quarkus. */
public final class TestNodes {

    private TestNodes() {
    }

    public record Node(EmbeddedIpfs ipfs, PrivKey key) implements AutoCloseable {

        Multiaddr address() {
            return ipfs.node.listenAddresses().getFirst().withP2P(ipfs.node.getPeerId());
        }

        void connect(Node other) {
            PeerId remote = other.ipfs.node.getPeerId();
            boolean connected = ipfs.node.getNetwork().getConnections().stream()
                    .anyMatch(c -> c.secureSession().getRemoteId().equals(remote));
            if (!connected) {
                ipfs.node.getNetwork().connect(other.address()).join();
            }
        }

        @Override
        public void close() throws Exception {
            ipfs.stop().join();
        }
    }

    static Node start() {
        PrivKey key = Ed25519Kt.generateEd25519KeyPair().getFirst();
        IdentitySection identity = new IdentitySection(key.bytes(), PeerId.fromPubKey(key.publicKey()));
        EmbeddedIpfs ipfs = EmbeddedIpfs.build(new RamRecordStore(), new RamBlockstore(), false, false,
                List.of(new MultiAddress("/ip4/127.0.0.1/tcp/0")), List.of(), identity, List.of(),
                (cid, peer, auth) -> CompletableFuture.completedFuture(true),
                Optional.empty(), Optional.empty(), Optional.empty());
        ipfs.start(false, false);
        return new Node(ipfs, key);
    }
}

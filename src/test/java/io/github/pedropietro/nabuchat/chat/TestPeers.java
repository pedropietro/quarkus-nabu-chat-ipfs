package io.github.pedropietro.nabuchat.chat;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.peergos.EmbeddedIpfs;

/** Standalone Nabu nodes, optionally in the chat room, for tests outside this package. */
public final class TestPeers {

    private TestPeers() {
    }

    public static Peer start() {
        return new Peer(TestNodes.start(), null);
    }

    public static Peer startInRoom() {
        TestNodes.Node node = TestNodes.start();
        List<ChatMessage> inbox = new CopyOnWriteArrayList<>();
        ChatRoom room = new ChatRoom(node.ipfs().node, node.key(), inbox::add, Clock.systemUTC(),
                Duration.ofMillis(500));
        return new Peer(node, room);
    }

    public record Peer(TestNodes.Node node, ChatRoom room) implements AutoCloseable {

        public EmbeddedIpfs ipfs() {
            return node.ipfs();
        }

        public String address() {
            return node.address().toString();
        }

        public String peerId() {
            return node.ipfs().node.getPeerId().toBase58();
        }

        public void connect(Peer other) {
            node.connect(other.node);
        }

        @Override
        public void close() throws Exception {
            if (room != null) {
                room.close();
            }
            node.close();
        }
    }
}

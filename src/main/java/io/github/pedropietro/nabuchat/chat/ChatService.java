package io.github.pedropietro.nabuchat.chat;

import io.github.pedropietro.nabuchat.config.ChatConfig;
import io.quarkiverse.ipfs.runtime.IpfsNodeInfo;
import io.quarkus.runtime.Startup;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.operators.multi.processors.BroadcastProcessor;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;
import org.peergos.EmbeddedIpfs;

/**
 * The public chat room of this node.
 *
 * <p>Joins the room on the embedded Nabu node at startup and streams every message, sent or
 * received, to {@link #messages()}.
 */
@Startup
@ApplicationScoped
public class ChatService {

    @Inject
    EmbeddedIpfs ipfs;

    @Inject
    IpfsNodeInfo node;

    @Inject
    ChatConfig config;

    private final BroadcastProcessor<ChatMessage> stream = BroadcastProcessor.create();
    private final AtomicReference<String> nickname = new AtomicReference<>();
    private ChatRoom room;

    @PostConstruct
    void join() {
        nickname.set(config.nickname().map(ChatLimits::normalizeNickname).orElse(null));
        room = new ChatRoom(ipfs.node, node.getPrivateKey(), stream::onNext);
    }

    @PreDestroy
    void leave() {
        room.close();
        stream.onComplete();
    }

    /** Messages from now on: received from peers and sent by this node. No history is kept. */
    public Multi<ChatMessage> messages() {
        return stream;
    }

    /** Signs and sends a message with the current nickname. */
    public CompletionStage<ChatMessage> send(String text) {
        return room.send(nickname.get(), text).thenApply(message -> {
            stream.onNext(message);
            return message;
        });
    }

    public Optional<String> nickname() {
        return Optional.ofNullable(nickname.get());
    }

    /**
     * Changes the nickname used for the next messages; blank removes it.
     *
     * @throws IllegalArgumentException if the nickname breaks {@link ChatLimits}
     */
    public Optional<String> changeNickname(String value) {
        String normalized = ChatLimits.normalizeNickname(value);
        nickname.set(normalized);
        return Optional.ofNullable(normalized);
    }

    /** Peer ID of this node, which is its identity in the room. */
    public String peerId() {
        return room.localPeerId();
    }

    /** Peers in the room that this node is connected to. */
    public Set<String> roomPeers() {
        return room.roomPeers();
    }

    /** Invites a connected peer to the room right away instead of waiting for the next sweep. */
    public void greet(io.libp2p.core.PeerId peer) {
        room.greetNow(peer);
    }
}

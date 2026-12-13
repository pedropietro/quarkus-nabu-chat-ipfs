package io.github.pedropietro.nabuchat.chat;

import io.libp2p.core.Connection;
import io.libp2p.core.ConnectionHandler;
import io.libp2p.core.Host;
import io.libp2p.core.PeerId;
import io.libp2p.core.crypto.KeyKt;
import io.libp2p.core.crypto.PrivKey;
import io.libp2p.core.crypto.PubKey;
import io.libp2p.core.multiformats.Multiaddr;
import io.libp2p.core.multistream.ProtocolBinding;
import io.libp2p.core.Stream;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpContent;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.jboss.logging.Logger;
import org.peergos.protocol.http.HttpProtocol;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The public chat room, spoken over libp2p between Nabu nodes.
 *
 * <p>Messages travel as HTTP requests over libp2p streams, using Nabu's {@code /http} protocol as
 * Peergos nabu-chat does. Each node sends a new message to every room peer it is connected to.
 * A node that receives a message it has not seen checks the author's signature, shows it and
 * relays it to its other room peers, so the message crosses the network even when the author is
 * not connected to everyone. Messages are only kept in memory long enough to drop duplicates.
 *
 * <p>A room peer is a connected peer that answered the chat greeting. The room greets every new
 * connection and retries peers that did not answer from time to time.
 *
 * <p>This class does not depend on CDI, so tests can run several rooms on several hosts in one JVM.
 */
public final class ChatRoom implements AutoCloseable {

    static final String HELLO_PATH = "/nabu-chat/v1/hello";
    static final String MESSAGE_PATH = "/nabu-chat/v1/messages";
    static final String MARKER_HEADER = "X-Nabu-Chat";
    static final int MAX_HOPS = 8;

    private static final Logger LOG = Logger.getLogger(ChatRoom.class);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration RETRY_NON_CHAT_PEER = Duration.ofMinutes(5);
    private static final int SEEN_CAPACITY = 10_000;

    private final Host host;
    private final PrivKey privateKey;
    private final String localPeerId;
    private final String publicKey;
    private final Consumer<ChatMessage> listener;
    private final Clock clock;
    private final JsonMapper json = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();
    private final HttpProtocol.Binding binding = new HttpProtocol.Binding(this::handle);
    private final ConnectionHandler onConnection = this::greetLater;
    private final Set<PeerId> roomPeers = ConcurrentHashMap.newKeySet();
    private final Map<PeerId, Instant> nonChatPeers = new ConcurrentHashMap<>();
    private final Set<PeerId> greeting = ConcurrentHashMap.newKeySet();
    private final Map<String, Boolean> seen = new LinkedHashMap<>(256, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > SEEN_CAPACITY;
        }
    };
    private final ExecutorService senders = Executors.newVirtualThreadPerTaskExecutor();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("nabu-chat-room").factory());

    /**
     * Joins the room on {@code host}, which must already be started.
     *
     * @param host       started libp2p host, such as the one of the embedded Nabu node
     * @param privateKey private key of {@code host}, used to sign outgoing messages
     * @param listener   receives every new valid message from other peers; must not block
     */
    public ChatRoom(Host host, PrivKey privateKey, Consumer<ChatMessage> listener) {
        this(host, privateKey, listener, Clock.systemUTC(), Duration.ofSeconds(15));
    }

    ChatRoom(Host host, PrivKey privateKey, Consumer<ChatMessage> listener, Clock clock, Duration sweepInterval) {
        this.host = host;
        this.privateKey = privateKey;
        this.localPeerId = host.getPeerId().toBase58();
        this.publicKey = Base64.getEncoder().encodeToString(KeyKt.marshalPublicKey(privateKey.publicKey()));
        this.listener = listener;
        this.clock = clock;
        @SuppressWarnings("unchecked")
        ProtocolBinding<Object> protocol = (ProtocolBinding<Object>) (ProtocolBinding<?>) binding;
        host.addProtocolHandler(protocol);
        host.addConnectionHandler(onConnection);
        scheduler.scheduleWithFixedDelay(this::sweep, 0, sweepInterval.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** Peer ID of this node, which is also its identity in the room. */
    public String localPeerId() {
        return localPeerId;
    }

    /** Base58 Peer IDs of the connected peers that are in the room. */
    public Set<String> roomPeers() {
        return roomPeers.stream().map(PeerId::toBase58).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /**
     * Signs a message and sends it to every room peer.
     *
     * @return the message as other peers will see it; completes once every peer was tried. A message
     *         sent while no peer is in the room reaches nobody.
     * @throws IllegalArgumentException if the text or nickname break {@link ChatLimits}
     */
    public CompletableFuture<ChatMessage> send(String nickname, String text) {
        String nick = ChatLimits.normalizeNickname(nickname);
        ChatLimits.validateText(text);
        Instant now = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
        String id = UUID.randomUUID().toString();
        var signed = new ChatEnvelope.Signed(ChatEnvelope.Signed.DOMAIN, ChatEnvelope.VERSION, id, localPeerId, nick,
                text, now.toEpochMilli());
        String sig = Base64.getEncoder().encodeToString(privateKey.sign(json.writeValueAsBytes(signed)));
        var envelope = new ChatEnvelope(ChatEnvelope.VERSION, id, localPeerId, publicKey, nick, text,
                now.toEpochMilli(), sig, 0);
        byte[] body = json.writeValueAsBytes(envelope);
        if (body.length > ChatLimits.MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("A mensagem é grande demais");
        }
        markSeen(localPeerId, id);
        ChatMessage message = new ChatMessage(localPeerId + "/" + id, localPeerId, Optional.ofNullable(nick), text, now, true);
        return broadcast(body, null).thenApply(ignored -> message);
    }

    // ---- receiving ------------------------------------------------------------------------------

    private void handle(Stream stream, FullHttpRequest request, Consumer<HttpContent> reply) {
        PeerId remote = stream.remotePeerId();
        HttpResponseStatus status;
        try {
            if (!HttpMethod.POST.equals(request.method())) {
                status = HttpResponseStatus.METHOD_NOT_ALLOWED;
            } else if (HELLO_PATH.equals(request.uri())) {
                addRoomPeer(remote);
                status = HttpResponseStatus.NO_CONTENT;
            } else if (MESSAGE_PATH.equals(request.uri())) {
                addRoomPeer(remote);
                status = receive(remote, request.content());
            } else {
                status = HttpResponseStatus.NOT_FOUND;
            }
        } catch (RuntimeException e) {
            LOG.debug("Chat request failed", e);
            status = HttpResponseStatus.INTERNAL_SERVER_ERROR;
        }
        FullHttpResponse response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status, Unpooled.EMPTY_BUFFER);
        response.headers().set(HttpHeaderNames.CONTENT_LENGTH, 0);
        response.headers().set(MARKER_HEADER, ChatEnvelope.VERSION);
        reply.accept(response);
    }

    private HttpResponseStatus receive(PeerId remote, ByteBuf content) {
        if (content.readableBytes() > ChatLimits.MAX_PAYLOAD_BYTES) {
            return HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE;
        }
        byte[] bytes = new byte[content.readableBytes()];
        content.getBytes(content.readerIndex(), bytes);
        Optional<ChatEnvelope> parsed = verify(bytes);
        if (parsed.isEmpty()) {
            return HttpResponseStatus.BAD_REQUEST;
        }
        ChatEnvelope envelope = parsed.get();
        if (!markSeen(envelope.from(), envelope.id())) {
            return HttpResponseStatus.OK; // duplicate
        }
        if (!envelope.from().equals(localPeerId)) {
            try {
                listener.accept(new ChatMessage(envelope.from() + "/" + envelope.id(), envelope.from(),
                        Optional.ofNullable(ChatLimits.normalizeNickname(envelope.nick())), envelope.text(),
                        Instant.ofEpochMilli(envelope.ts()), false));
            } catch (RuntimeException e) {
                LOG.warn("Chat listener failed", e);
            }
        }
        if (envelope.hops() < MAX_HOPS) {
            byte[] relayed = json.writeValueAsBytes(envelope.relayed());
            // Skip the peer it came from and the author, who both have it already.
            Set<PeerId> skip = new java.util.HashSet<>(List.of(remote, PeerId.fromBase58(envelope.from())));
            scheduler.execute(() -> broadcast(relayed, skip));
        }
        return HttpResponseStatus.ACCEPTED;
    }

    /** Parses an envelope and checks its signature, limits and author. */
    Optional<ChatEnvelope> verify(byte[] bytes) {
        try {
            ChatEnvelope envelope = json.readValue(bytes, ChatEnvelope.class);
            if (envelope.v() != ChatEnvelope.VERSION || envelope.id() == null || envelope.id().length() > 64
                    || envelope.from() == null || envelope.pub() == null || envelope.sig() == null
                    || envelope.hops() < 0) {
                return Optional.empty();
            }
            ChatLimits.normalizeNickname(envelope.nick());
            ChatLimits.validateText(envelope.text());
            PubKey key = KeyKt.unmarshalPublicKey(Base64.getDecoder().decode(envelope.pub()));
            if (!PeerId.fromPubKey(key).toBase58().equals(envelope.from())) {
                return Optional.empty();
            }
            byte[] signed = json.writeValueAsBytes(envelope.signed());
            if (!key.verify(signed, Base64.getDecoder().decode(envelope.sig()))) {
                return Optional.empty();
            }
            return Optional.of(envelope);
        } catch (JacksonException | IllegalArgumentException e) {
            LOG.debugf("Dropping malformed chat message: %s", e.getMessage());
            return Optional.empty();
        } catch (RuntimeException e) {
            LOG.debugf(e, "Dropping chat message with an unusable key");
            return Optional.empty();
        }
    }

    /**
     * Records a message; returns false if it was already seen. Ids are chosen by authors, so they
     * are scoped to the verified author: nobody can suppress another author's message by reusing
     * its id.
     */
    private boolean markSeen(String author, String id) {
        synchronized (seen) {
            return seen.put(author + "/" + id, Boolean.TRUE) == null;
        }
    }

    // ---- sending --------------------------------------------------------------------------------

    private CompletableFuture<Void> broadcast(byte[] body, Set<PeerId> except) {
        List<CompletableFuture<Void>> sends = roomPeers.stream()
                .filter(peer -> except == null || !except.contains(peer))
                .map(peer -> post(peer, MESSAGE_PATH, body)
                        .<Void>handle((response, failure) -> {
                            if (failure != null) {
                                LOG.debugf("Peer %s left the room: %s", peer, failure.getMessage());
                                roomPeers.remove(peer);
                            }
                            return null;
                        }))
                .toList();
        return CompletableFuture.allOf(sends.toArray(CompletableFuture[]::new));
    }

    private CompletableFuture<HttpResponseStatus> post(PeerId peer, String path, byte[] body) {
        return CompletableFuture.supplyAsync(() -> {
            FullHttpRequest request = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.POST, path,
                    Unpooled.copiedBuffer(body));
            request.headers().set(HttpHeaderNames.CONTENT_LENGTH, body.length);
            try {
                HttpProtocol.HttpController controller = binding.dial(host, peer, knownAddresses(peer))
                        .getController().get(REQUEST_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
                FullHttpResponse response = controller.send(request.retain())
                        .get(REQUEST_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
                try {
                    if (!response.headers().contains(MARKER_HEADER) || response.status().code() >= 500) {
                        throw new IllegalStateException("not a chat peer: " + response.status());
                    }
                    return response.status();
                } finally {
                    response.release();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CompletionException(e);
            } catch (ExecutionException e) {
                throw new CompletionException(e.getCause());
            } catch (TimeoutException e) {
                throw new CompletionException(e);
            } finally {
                request.release();
            }
        }, senders);
    }

    private Multiaddr[] knownAddresses(PeerId peer) {
        try {
            Collection<Multiaddr> addresses = host.getAddressBook().get(peer).get(1, TimeUnit.SECONDS);
            return addresses == null ? new Multiaddr[0] : addresses.toArray(Multiaddr[]::new);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Multiaddr[0];
        } catch (ExecutionException | TimeoutException e) {
            return new Multiaddr[0];
        }
    }

    // ---- room membership ------------------------------------------------------------------------

    private void greetLater(Connection connection) {
        PeerId peer = connection.secureSession().getRemoteId();
        // Give the remote node a moment to finish setting up its side of the connection.
        scheduler.schedule(() -> greet(peer), 300, TimeUnit.MILLISECONDS);
    }

    private void greet(PeerId peer) {
        if (roomPeers.contains(peer) || !greeting.add(peer)) {
            return;
        }
        post(peer, HELLO_PATH, new byte[0]).whenComplete((status, failure) -> {
            greeting.remove(peer);
            if (failure == null && status.code() < 300) {
                addRoomPeer(peer);
            } else {
                nonChatPeers.put(peer, clock.instant());
            }
        });
    }

    private void addRoomPeer(PeerId peer) {
        nonChatPeers.remove(peer);
        if (roomPeers.add(peer)) {
            LOG.debugf("Peer %s joined the room", peer);
        }
    }

    /** Greets connected peers the room does not know yet and forgets peers that disconnected. */
    void sweep() {
        try {
            Set<PeerId> connected = ConcurrentHashMap.newKeySet();
            for (Connection connection : host.getNetwork().getConnections()) {
                connected.add(connection.secureSession().getRemoteId());
            }
            roomPeers.retainAll(connected);
            Instant retryBefore = clock.instant().minus(RETRY_NON_CHAT_PEER);
            nonChatPeers.values().removeIf(lastTry -> lastTry.isBefore(retryBefore));
            for (PeerId peer : connected) {
                if (!roomPeers.contains(peer) && !nonChatPeers.containsKey(peer)) {
                    greet(peer);
                }
            }
        } catch (RuntimeException e) {
            LOG.debug("Room sweep failed", e);
        }
    }

    /** Greets a peer right away, for example after connecting to it on purpose. */
    public void greetNow(PeerId peer) {
        nonChatPeers.remove(peer);
        greet(peer);
    }

    @Override
    public void close() {
        scheduler.shutdownNow();
        senders.shutdownNow();
        host.removeConnectionHandler(onConnection);
        @SuppressWarnings("unchecked")
        ProtocolBinding<Object> protocol = (ProtocolBinding<Object>) (ProtocolBinding<?>) binding;
        host.removeProtocolHandler(protocol);
    }
}

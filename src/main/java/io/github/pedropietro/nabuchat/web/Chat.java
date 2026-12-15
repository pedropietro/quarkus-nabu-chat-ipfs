package io.github.pedropietro.nabuchat.web;

import io.github.pedropietro.nabuchat.chat.ChatMessage;
import io.github.pedropietro.nabuchat.chat.ChatService;
import io.github.pedropietro.nabuchat.discovery.NodeAddresses;
import io.github.pedropietro.nabuchat.discovery.PeerDiscovery;
import io.github.pedropietro.nabuchat.discovery.PeerUnreachableException;
import io.quarkiverse.renarde.htmx.HxController;
import io.quarkus.qute.CheckedTemplate;
import io.quarkus.qute.TemplateInstance;
import io.smallrye.mutiny.Multi;
import io.vertx.core.http.Cookie;
import io.vertx.core.http.CookieSameSite;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.sse.OutboundSseEvent;
import jakarta.ws.rs.sse.Sse;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jboss.resteasy.reactive.RestCookie;
import org.jboss.resteasy.reactive.RestForm;
import org.peergos.EmbeddedIpfs;

/**
 * The chat web page, rendered on the server with Qute.
 *
 * <p>Every form posts with htmx and gets back only the fragment it changes. Without JavaScript the same
 * forms still work: the action redirects to the page and the outcome travels in the flash scope.
 */
@Path("/v2")
public class Chat extends HxController {

    /** How long a form waits for the P2P network before giving up. */
    private static final long NETWORK_TIMEOUT_SECONDS = 30;

    @CheckedTemplate
    static class Templates {
        static native TemplateInstance index(NodePanel node, NicknameForm nickname, ConnectForm connect,
                ComposerForm composer);

        static native TemplateInstance index$status(NodePanel node);

        static native TemplateInstance index$peers(NodePanel node);

        static native TemplateInstance index$nickname(NicknameForm nickname);

        static native TemplateInstance index$connect(ConnectForm connect);

        static native TemplateInstance index$composer(ComposerForm composer);

        static native TemplateInstance message(MessageItem message);
    }

    /** Remembers the nickname in the browser, since the node forgets it when it restarts. */
    static final String NICKNAME_COOKIE = "nabu-chat-nickname";

    /** Keeps idle streams open through proxies that close silent connections. */
    static final Duration HEARTBEAT = Duration.ofSeconds(15);

    @Inject
    ChatService chat;

    @Inject
    PeerDiscovery discovery;

    @Inject
    NodeAddresses addresses;

    @Inject
    EmbeddedIpfs ipfs;

    @Inject
    Sse sse;

    @GET
    @Path("")
    public TemplateInstance index(@RestCookie(NICKNAME_COOKIE) String savedNickname) {
        if (savedNickname != null && chat.nickname().isEmpty()) {
            try {
                chat.changeNickname(savedNickname);
            } catch (IllegalArgumentException e) {
                // A cookie this app did not write; ignore it.
            }
        }
        String connectError = flashed("connectError");
        String connectOk = flashed("connectOk");
        ConnectForm connect = connectError != null ? new ConnectForm(flashedOr("multiaddr", ""), false, connectError)
                : new ConnectForm("", connectOk == null ? null : true, connectOk);
        return Templates.index(nodePanel(),
                new NicknameForm(chat.nickname().orElse(""), flashed("nicknameError")),
                connect,
                new ComposerForm(flashedOr("draft", ""), flashed("sendError")));
    }

    /** Room status, which the page refreshes every few seconds. */
    @GET
    @Path("/status")
    public TemplateInstance status() {
        onlyHxRequest();
        return Templates.index$status(nodePanel());
    }

    /** Peers in the room, which the page refreshes every few seconds. */
    @GET
    @Path("/peers")
    public TemplateInstance peers() {
        onlyHxRequest();
        return Templates.index$peers(nodePanel());
    }

    @POST
    @Path("/nickname")
    public TemplateInstance nickname(@RestForm String nickname) {
        NicknameForm form;
        try {
            form = new NicknameForm(chat.changeNickname(nickname).orElse(""), null);
        } catch (IllegalArgumentException e) {
            form = new NicknameForm(nickname == null ? "" : nickname, e.getMessage());
        }
        if (form.error() == null) {
            rememberNickname(form.value());
        }
        if (!isHxRequest()) {
            flash("nicknameError", form.error());
            index(null);
        }
        return Templates.index$nickname(form);
    }

    @POST
    @Path("/connect")
    public TemplateInstance connect(@RestForm String multiaddr) {
        ConnectForm form;
        if (multiaddr == null || multiaddr.isBlank()) {
            form = new ConnectForm("", false, "Informe um multiaddr");
        } else {
            try {
                String peerId = await(discovery.connect(multiaddr));
                form = new ConnectForm("", true, "Conectado a " + PeerLabel.shortPeerId(peerId));
                // The status fragment listens for this to show the new peer right away.
                hx(HxResponseHeader.TRIGGER, "node-changed");
            } catch (IllegalArgumentException e) {
                form = new ConnectForm(multiaddr, false, e.getMessage());
            } catch (PeerUnreachableException | TimeoutException e) {
                form = new ConnectForm(multiaddr, false,
                        "Não foi possível conectar ao peer. Confira o endereço e se ele está online.");
            }
        }
        if (!isHxRequest()) {
            flash(form.ok() ? "connectOk" : "connectError", form.status());
            flash("multiaddr", form.value());
            index(null);
        }
        return Templates.index$connect(form);
    }

    @POST
    @Path("/send")
    public TemplateInstance send(@RestForm String text) {
        ComposerForm form;
        try {
            await(chat.send(text));
            form = new ComposerForm("", null);
        } catch (IllegalArgumentException e) {
            form = new ComposerForm(text == null ? "" : text, e.getMessage());
        } catch (RuntimeException | TimeoutException e) {
            form = new ComposerForm(text == null ? "" : text, "Não foi possível enviar a mensagem. Tente de novo.");
        }
        if (!isHxRequest()) {
            flash("sendError", form.error());
            flash("draft", form.draft());
            index(null);
        }
        return Templates.index$composer(form);
    }

    /**
     * New messages as server-sent events, each one the HTML of a message ready to append to the list.
     * There is no history: the stream starts with the next message.
     */
    @GET
    @Path("/messages")
    @Produces(MediaType.SERVER_SENT_EVENTS)
    public Multi<OutboundSseEvent> messages() {
        Multi<OutboundSseEvent> messages = chat.messages()
                .map(message -> sse.newEventBuilder().name("message")
                        .data(Templates.message(MessageItem.of(message)).render()).build());
        Multi<OutboundSseEvent> heartbeats = Multi.createFrom().ticks().every(HEARTBEAT)
                .map(tick -> sse.newEventBuilder().comment("heartbeat").build());
        return Multi.createBy().merging().streams(messages, heartbeats);
    }

    private void rememberNickname(String nickname) {
        Cookie cookie = Cookie.cookie(NICKNAME_COOKIE, nickname == null ? "" : nickname)
                .setPath("/").setHttpOnly(true).setSameSite(CookieSameSite.LAX)
                .setMaxAge(nickname == null || nickname.isEmpty() ? 0 : Duration.ofDays(365).toSeconds());
        response.addCookie(cookie);
    }

    private NodePanel nodePanel() {
        return new NodePanel(chat.peerId(), addresses.shareable(), connectedPeers(),
                chat.roomPeers().stream().sorted().toList());
    }

    private int connectedPeers() {
        return (int) ipfs.node.getNetwork().getConnections().stream()
                .map(connection -> connection.secureSession().getRemoteId())
                .distinct()
                .count();
    }

    private String flashed(String key) {
        Object value = flash.get(key);
        return value == null ? null : value.toString();
    }

    private String flashedOr(String key, String fallback) {
        String value = flashed(key);
        return value == null ? fallback : value;
    }

    /**
     * Waits for the P2P network. Form actions run on a worker thread, so blocking here is fine and keeps
     * the redirect of the no-JavaScript path simple.
     */
    private static <T> T await(CompletionStage<T> stage) throws TimeoutException {
        try {
            return stage.toCompletableFuture().get(NETWORK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw new IllegalStateException(e.getCause());
        }
    }

    /**
     * This node as the page shows it.
     *
     * @param addresses      multiaddrs others can use to connect
     * @param connectedPeers libp2p connections, chat or not
     * @param roomPeers      Peer IDs of the connected peers in the chat room
     */
    public record NodePanel(String peerId, List<String> addresses, int connectedPeers, List<String> roomPeers) {
    }

    /**
     * A message as the page shows it.
     *
     * @param author   nickname, "Anônimo" without one, or "Você" for this node's own messages
     * @param sentAt   ISO-8601 instant; the page shows it in the browser's time zone
     * @param time     hour and minute in UTC, shown until the browser formats {@code sentAt}
     */
    public record MessageItem(String peerId, String author, String text, String sentAt, String time, boolean own) {

        private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneOffset.UTC);

        static MessageItem of(ChatMessage message) {
            String author = message.own() ? "Você" : message.nickname().orElse("Anônimo");
            return new MessageItem(message.peerId(), author, message.text(), message.sentAt().toString(),
                    TIME.format(message.sentAt()), message.own());
        }
    }

    /** The nickname form, with what the user typed and the error, if any. */
    public record NicknameForm(String value, String error) {
    }

    /** The connect form. {@code ok} is null before any attempt. */
    public record ConnectForm(String value, Boolean ok, String status) {
    }

    /** The message composer, with the draft kept after an error. */
    public record ComposerForm(String draft, String error) {
    }
}

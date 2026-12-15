package io.github.pedropietro.nabuchat.web;

import io.github.pedropietro.nabuchat.chat.ChatService;
import io.github.pedropietro.nabuchat.discovery.NodeAddresses;
import io.github.pedropietro.nabuchat.discovery.PeerDiscovery;
import io.github.pedropietro.nabuchat.discovery.PeerUnreachableException;
import io.quarkiverse.renarde.htmx.HxController;
import io.quarkus.qute.CheckedTemplate;
import io.quarkus.qute.TemplateInstance;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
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
    }

    @Inject
    ChatService chat;

    @Inject
    PeerDiscovery discovery;

    @Inject
    NodeAddresses addresses;

    @Inject
    EmbeddedIpfs ipfs;

    @GET
    @Path("")
    public TemplateInstance index() {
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
        if (!isHxRequest()) {
            flash("nicknameError", form.error());
            index();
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
            index();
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
            index();
        }
        return Templates.index$composer(form);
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

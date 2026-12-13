package io.github.pedropietro.nabuchat.api;

import io.github.pedropietro.nabuchat.chat.ChatService;
import io.github.pedropietro.nabuchat.discovery.NodeAddresses;
import io.github.pedropietro.nabuchat.discovery.PeerDiscovery;
import io.github.pedropietro.nabuchat.discovery.PeerUnreachableException;
import io.quarkus.runtime.annotations.RegisterForReflection;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.concurrent.CompletionStage;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;
import org.peergos.EmbeddedIpfs;

/**
 * REST API of the chat UI. New messages arrive through the {@code /ws/chat} WebSocket; everything
 * else goes through here.
 */
@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class ChatResource {

    @RegisterForReflection
    public record SendRequest(String text) {
    }

    @RegisterForReflection
    public record NicknameRequest(String nickname) {
    }

    @RegisterForReflection
    public record ConnectRequest(String multiaddr) {
    }

    @RegisterForReflection
    public record ConnectResult(String peerId) {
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
    @Path("/node")
    public NodeView node() {
        return new NodeView(chat.peerId(), chat.nickname().orElse(null), addresses.shareable(),
                connectedPeers(), chat.roomPeers().stream().sorted().toList());
    }

    @POST
    @Path("/messages")
    public CompletionStage<Response> send(SendRequest request) {
        return chat.send(request == null ? null : request.text())
                .thenApply(message -> Response.status(Response.Status.CREATED).entity(MessageView.of(message)).build());
    }

    @PUT
    @Path("/nickname")
    public NicknameRequest changeNickname(NicknameRequest request) {
        return new NicknameRequest(chat.changeNickname(request == null ? null : request.nickname()).orElse(null));
    }

    @POST
    @Path("/peers")
    public CompletionStage<ConnectResult> connect(ConnectRequest request) {
        if (request == null || request.multiaddr() == null || request.multiaddr().isBlank()) {
            throw new IllegalArgumentException("Informe um multiaddr");
        }
        return discovery.connect(request.multiaddr()).thenApply(ConnectResult::new);
    }

    @ServerExceptionMapper
    public Response invalidInput(IllegalArgumentException e) {
        return Response.status(Response.Status.BAD_REQUEST).entity(new ApiError(e.getMessage())).build();
    }

    @ServerExceptionMapper
    public Response unreachable(PeerUnreachableException e) {
        return Response.status(Response.Status.BAD_GATEWAY)
                .entity(new ApiError("Não foi possível conectar ao peer. Confira o endereço e se ele está online."))
                .build();
    }

    private int connectedPeers() {
        return (int) ipfs.node.getNetwork().getConnections().stream()
                .map(connection -> connection.secureSession().getRemoteId())
                .distinct()
                .count();
    }
}

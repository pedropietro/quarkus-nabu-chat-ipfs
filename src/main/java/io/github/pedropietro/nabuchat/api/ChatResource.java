package io.github.pedropietro.nabuchat.api;

import io.github.pedropietro.nabuchat.chat.ChatService;
import io.github.pedropietro.nabuchat.discovery.PeerDiscovery;
import io.github.pedropietro.nabuchat.discovery.PeerUnreachableException;
import io.quarkiverse.ipfs.runtime.SwarmService;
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
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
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
    SwarmService swarm;

    @Inject
    EmbeddedIpfs ipfs;

    @GET
    @Path("/node")
    public NodeView node() {
        return new NodeView(chat.peerId(), chat.nickname().orElse(null), shareableAddresses(),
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

    /**
     * The node's listen addresses, with wildcard IPs ({@code 0.0.0.0}) replaced by this machine's
     * IPv4 addresses, so they can be pasted into another node.
     */
    List<String> shareableAddresses() {
        Set<String> result = new LinkedHashSet<>();
        for (String address : swarm.getSwarmAddresses()) {
            if (address.startsWith("/ip4/0.0.0.0/")) {
                String rest = address.substring("/ip4/0.0.0.0".length());
                for (String ip : localIpv4Addresses()) {
                    result.add("/ip4/" + ip + rest);
                }
            } else {
                result.add(address);
            }
        }
        return new ArrayList<>(result);
    }

    private static List<String> localIpv4Addresses() {
        List<String> ips = new ArrayList<>();
        try {
            for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nic.isUp()) {
                    continue;
                }
                for (InetAddress address : Collections.list(nic.getInetAddresses())) {
                    if (address instanceof Inet4Address) {
                        ips.add(address.getHostAddress());
                    }
                }
            }
        } catch (SocketException e) {
            ips.add("127.0.0.1");
        }
        // Non-loopback first: those are the ones another machine can use.
        ips.sort((a, b) -> Boolean.compare(a.startsWith("127."), b.startsWith("127.")));
        return ips;
    }
}

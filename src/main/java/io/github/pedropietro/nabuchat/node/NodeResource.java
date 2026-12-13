package io.github.pedropietro.nabuchat.node;

import io.quarkiverse.ipfs.runtime.SwarmService;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

/** Exposes the identity and connectivity of the embedded IPFS node. */
@Path("/api/node")
@Produces(MediaType.APPLICATION_JSON)
public class NodeResource {

    @Inject
    SwarmService swarm;

    @GET
    public NodeStatus status() {
        return new NodeStatus(swarm.getLocalPeerId(), swarm.getSwarmAddresses(), swarm.listPeers());
    }
}

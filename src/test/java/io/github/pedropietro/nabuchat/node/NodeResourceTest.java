package io.github.pedropietro.nabuchat.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import io.quarkiverse.ipfs.runtime.IpfsNodeInfo;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

@QuarkusTest
class NodeResourceTest {

    @Inject
    NodeResource resource;

    @Inject
    IpfsNodeInfo nodeInfo;

    @Test
    void reportsTheEmbeddedNodeIdentity() {
        NodeStatus status = resource.status();

        assertEquals(nodeInfo.getPeerIdBase58(), status.peerId());
        assertFalse(status.addresses().isEmpty(), "the node should listen on at least one address");
        assertNotNull(status.peers());
    }
}

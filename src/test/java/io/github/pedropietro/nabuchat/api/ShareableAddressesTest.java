package io.github.pedropietro.nabuchat.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class ShareableAddressesTest {

    private static final String PEER = "/p2p/12D3KooWEooYUUPGhPPhy5nW6jU6uLa2Yg2PW1z7oAZ2XMNi6U39";

    @Test
    void replacesTheIpv4WildcardWithLocalAddresses() {
        assertEquals(List.of("/ip4/192.168.0.5/tcp/4001" + PEER, "/ip4/127.0.0.1/tcp/4001" + PEER),
                ChatResource.shareable(List.of("/ip4/0.0.0.0/tcp/4001" + PEER), List.of("192.168.0.5", "127.0.0.1")));
    }

    @Test
    void treatsTheDualStackWildcardLikeTheIpv4One() {
        // Reported by libp2p when the IPv4 wildcard is bound on a dual-stack (IPv6) socket.
        assertEquals(List.of("/ip4/10.1.0.4/tcp/4182" + PEER, "/ip4/127.0.0.1/tcp/4182" + PEER),
                ChatResource.shareable(List.of("/ip6/::/tcp/4182" + PEER), List.of("10.1.0.4", "127.0.0.1")));
    }

    @Test
    void keepsSpecificAddressesAndDropsDuplicates() {
        assertEquals(List.of("/ip4/10.0.0.2/tcp/4001" + PEER, "/ip6/fe80::1/tcp/4001" + PEER),
                ChatResource.shareable(List.of("/ip4/10.0.0.2/tcp/4001" + PEER, "/ip6/fe80::1/tcp/4001" + PEER,
                        "/ip4/0.0.0.0/tcp/4001" + PEER), List.of("10.0.0.2")));
    }
}

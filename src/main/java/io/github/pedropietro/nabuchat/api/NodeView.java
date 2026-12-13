package io.github.pedropietro.nabuchat.api;

import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.List;

/**
 * This node as the UI shows it.
 *
 * @param peerId         Peer ID, which is also the chat identity
 * @param nickname       current nickname, or {@code null}
 * @param addresses      multiaddrs others can use to connect, each ending in this node's Peer ID
 * @param connectedPeers number of libp2p peers connected, chat or not
 * @param roomPeers      Peer IDs of the connected peers in the chat room
 */
@RegisterForReflection
public record NodeView(String peerId, String nickname, List<String> addresses, int connectedPeers,
        List<String> roomPeers) {
}

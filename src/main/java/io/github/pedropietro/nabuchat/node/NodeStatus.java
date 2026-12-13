package io.github.pedropietro.nabuchat.node;

import java.util.List;

/**
 * Snapshot of the embedded Nabu node, as shown in the chat UI.
 *
 * @param peerId    base58 Peer ID; it is also the chat identity of this node
 * @param addresses multiaddrs other peers can dial to reach this node
 * @param peers     Peer IDs of the currently connected peers
 */
public record NodeStatus(String peerId, List<String> addresses, List<String> peers) {
}

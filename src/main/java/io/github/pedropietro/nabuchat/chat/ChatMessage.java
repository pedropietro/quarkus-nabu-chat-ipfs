package io.github.pedropietro.nabuchat.chat;

import java.time.Instant;
import java.util.Optional;

/**
 * A chat message as seen by this node.
 *
 * <p>The author's Peer ID comes from the libp2p signature on the gossipsub message, so it cannot be
 * forged. The nickname travels inside the signed payload, so it is the one the author chose, but
 * nicknames are not unique: the UI shows them next to the Peer ID.
 *
 * @param id       unique id of the message in the room: author Peer ID and the id the author chose
 * @param peerId   base58 Peer ID of the author
 * @param nickname nickname chosen by the author, if any
 * @param text     message text
 * @param sentAt   time the author says the message was sent
 * @param own      whether this node sent the message
 */
public record ChatMessage(String id, String peerId, Optional<String> nickname, String text, Instant sentAt,
        boolean own) {
}

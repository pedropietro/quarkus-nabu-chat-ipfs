package io.github.pedropietro.nabuchat.chat;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * Wire format of a chat message, version {@value #VERSION}.
 *
 * <p>Everything but {@code sig} and {@code hops} is covered by the author's signature, see
 * {@link Signed}. {@code hops} counts how many times the message was relayed and stops it from
 * travelling forever if a node forgets it saw it.
 *
 * @param v    format version
 * @param id   random id chosen by the author; peers use it to drop duplicates
 * @param from base58 Peer ID of the author
 * @param pub  base64 libp2p public key of the author; must match {@code from}
 * @param nick optional nickname
 * @param text message text
 * @param ts   send time in epoch milliseconds
 * @param sig  base64 signature of {@link Signed} with the author's key
 * @param hops number of relays so far
 */
// Serialized by ChatRoom's own JsonMapper, so the native image needs it registered explicitly.
@RegisterForReflection
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChatEnvelope(int v, String id, String from, String pub, String nick, String text, long ts, String sig,
        int hops) {

    public static final int VERSION = 1;

    /** The signed part of the envelope. Field order is fixed so every node serializes it the same way. */
    @RegisterForReflection
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonPropertyOrder({ "domain", "v", "id", "from", "nick", "text", "ts" })
    public record Signed(String domain, int v, String id, String from, String nick, String text, long ts) {

        /** Keeps a chat signature from being valid in any other context. */
        public static final String DOMAIN = "nabu-chat/message";
    }

    Signed signed() {
        return new Signed(Signed.DOMAIN, v, id, from, nick, text, ts);
    }

    ChatEnvelope relayed() {
        return new ChatEnvelope(v, id, from, pub, nick, text, ts, sig, hops + 1);
    }
}

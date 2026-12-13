package io.github.pedropietro.nabuchat.api;

import io.github.pedropietro.nabuchat.chat.ChatMessage;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.time.Instant;

/**
 * A chat message as the UI receives it.
 *
 * @param nickname author's nickname, or {@code null}
 * @param own      whether this node sent it
 */
@RegisterForReflection
public record MessageView(String id, String peerId, String nickname, String text, Instant sentAt, boolean own) {

    public static MessageView of(ChatMessage message) {
        return new MessageView(message.id(), message.peerId(), message.nickname().orElse(null), message.text(),
                message.sentAt(), message.own());
    }
}

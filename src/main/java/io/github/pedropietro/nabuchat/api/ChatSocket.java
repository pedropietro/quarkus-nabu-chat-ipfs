package io.github.pedropietro.nabuchat.api;

import io.github.pedropietro.nabuchat.chat.ChatService;
import io.quarkus.websockets.next.OnOpen;
import io.quarkus.websockets.next.WebSocket;
import io.smallrye.mutiny.Multi;
import jakarta.inject.Inject;

/**
 * Streams chat messages to the UI as they arrive, as JSON {@link MessageView} objects. There is no
 * history: a client sees the messages sent after it connected.
 */
@WebSocket(path = "/ws/chat")
public class ChatSocket {

    @Inject
    ChatService chat;

    @OnOpen
    public Multi<MessageView> stream() {
        return chat.messages().map(MessageView::of);
    }
}

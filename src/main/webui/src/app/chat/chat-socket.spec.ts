import { ChatSocket } from './chat-socket';
import { MessageView } from './chat-api';

describe('ChatSocket', () => {
  it('ignores a message it already shows', () => {
    const original = globalThis.WebSocket;
    // No server in unit tests: keep the socket from connecting.
    (globalThis as { WebSocket?: unknown }).WebSocket = undefined;
    try {
      const socket = new ChatSocket();
      const message: MessageView = {
        id: 'p/1',
        peerId: 'p',
        nickname: null,
        text: 'oi',
        sentAt: '',
        own: false,
      };
      socket.receive(message);
      socket.receive(message);
      expect(socket.messages().length).toBe(1);
      socket.ngOnDestroy();
    } finally {
      (globalThis as { WebSocket?: unknown }).WebSocket = original;
    }
  });
});

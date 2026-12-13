import { Injectable, OnDestroy, signal } from '@angular/core';
import { MessageView } from './chat-api';

/** Most messages kept on screen; older ones are dropped since there is no history anyway. */
const MAX_MESSAGES = 500;

/**
 * Receives chat messages from the /ws/chat WebSocket and reconnects when the connection drops.
 * Messages sent while the page was disconnected are not recovered: the chat keeps no history.
 */
@Injectable({ providedIn: 'root' })
export class ChatSocket implements OnDestroy {
  readonly messages = signal<MessageView[]>([]);
  readonly connected = signal(false);

  private socket?: WebSocket;
  private retry?: ReturnType<typeof setTimeout>;
  private retryDelay = 1000;
  private closed = false;

  constructor() {
    this.open();
  }

  private open(): void {
    if (typeof WebSocket === 'undefined') {
      return;
    }
    const scheme = location.protocol === 'https:' ? 'wss' : 'ws';
    const socket = new WebSocket(`${scheme}://${location.host}/ws/chat`);
    this.socket = socket;
    socket.onopen = () => {
      this.connected.set(true);
      this.retryDelay = 1000;
    };
    socket.onmessage = (event) => this.receive(JSON.parse(event.data) as MessageView);
    socket.onclose = () => {
      this.connected.set(false);
      if (!this.closed) {
        this.retry = setTimeout(() => this.open(), this.retryDelay);
        this.retryDelay = Math.min(this.retryDelay * 2, 15000);
      }
    };
  }

  /** Adds a message unless it is already on screen. */
  receive(message: MessageView): void {
    this.messages.update((list) =>
      list.some((m) => m.id === message.id) ? list : [...list, message].slice(-MAX_MESSAGES),
    );
  }

  ngOnDestroy(): void {
    this.closed = true;
    clearTimeout(this.retry);
    this.socket?.close();
  }
}

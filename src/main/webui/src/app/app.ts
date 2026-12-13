import { DatePipe } from '@angular/common';
import {
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { ChatApi, MessageView, NodeView } from './chat/chat-api';
import { ChatSocket } from './chat/chat-socket';
import { shortPeerId } from './chat/peer-label';

const NICKNAME_KEY = 'nabu-chat.nickname';
const NODE_REFRESH_MS = 5000;

@Component({
  selector: 'app-root',
  imports: [DatePipe],
  templateUrl: './app.html',
  styleUrl: './app.scss',
})
export class App {
  private readonly api = inject(ChatApi);
  private readonly socket = inject(ChatSocket);

  protected readonly shortPeerId = shortPeerId;
  protected readonly node = signal<NodeView | null>(null);
  protected readonly nodeError = signal(false);
  protected readonly messages = this.socket.messages;
  protected readonly live = this.socket.connected;

  protected readonly draft = signal('');
  protected readonly sending = signal(false);
  protected readonly sendError = signal<string | null>(null);

  protected readonly nicknameDraft = signal('');
  protected readonly nicknameError = signal<string | null>(null);

  protected readonly peerDraft = signal('');
  protected readonly connecting = signal(false);
  protected readonly peerStatus = signal<{ ok: boolean; text: string } | null>(null);

  protected readonly copied = signal<string | null>(null);
  protected readonly roomSize = computed(() => this.node()?.roomPeers.length ?? 0);

  private readonly messageList = viewChild<ElementRef<HTMLElement>>('messageList');

  constructor() {
    this.refreshNode(true);
    const timer = setInterval(() => this.refreshNode(false), NODE_REFRESH_MS);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));

    // Keep the newest message in view.
    effect(() => {
      this.messages();
      const list = this.messageList()?.nativeElement;
      if (list) {
        queueMicrotask(() => (list.scrollTop = list.scrollHeight));
      }
    });
  }

  private refreshNode(first: boolean): void {
    this.api.node().subscribe({
      next: (node) => {
        this.node.set(node);
        this.nodeError.set(false);
        if (first) {
          this.restoreNickname(node);
        }
      },
      error: () => this.nodeError.set(true),
    });
  }

  /** The node forgets the nickname when it restarts; the browser remembers it. */
  private restoreNickname(node: NodeView): void {
    const saved = localStorage.getItem(NICKNAME_KEY);
    if (node.nickname) {
      this.nicknameDraft.set(node.nickname);
    } else if (saved) {
      this.nicknameDraft.set(saved);
      this.saveNickname();
    }
  }

  protected authorName(message: MessageView): string {
    return message.nickname ?? 'Anônimo';
  }

  protected send(event: Event): void {
    event.preventDefault();
    const text = this.draft().trim();
    if (!text || this.sending()) {
      return;
    }
    this.sending.set(true);
    this.sendError.set(null);
    this.api.send(text).subscribe({
      next: () => {
        // Keep anything typed while the message was on its way.
        if (this.draft().trim() === text) {
          this.draft.set('');
        }
        this.sending.set(false);
      },
      error: (error: Error) => {
        this.sendError.set(error.message);
        this.sending.set(false);
      },
    });
  }

  protected sendOnEnter(event: KeyboardEvent): void {
    if (event.key === 'Enter' && !event.shiftKey) {
      this.send(event);
    }
  }

  protected saveNickname(event?: Event): void {
    event?.preventDefault();
    const nickname = this.nicknameDraft().trim() || null;
    this.nicknameError.set(null);
    this.api.changeNickname(nickname).subscribe({
      next: (result) => {
        this.nicknameDraft.set(result.nickname ?? '');
        if (result.nickname) {
          localStorage.setItem(NICKNAME_KEY, result.nickname);
        } else {
          localStorage.removeItem(NICKNAME_KEY);
        }
        this.node.update((node) => (node ? { ...node, nickname: result.nickname } : node));
      },
      error: (error: Error) => this.nicknameError.set(error.message),
    });
  }

  protected connect(event: Event): void {
    event.preventDefault();
    const multiaddr = this.peerDraft().trim();
    if (!multiaddr || this.connecting()) {
      return;
    }
    this.connecting.set(true);
    this.peerStatus.set(null);
    this.api.connect(multiaddr).subscribe({
      next: (result) => {
        this.peerDraft.set('');
        this.connecting.set(false);
        this.peerStatus.set({ ok: true, text: `Conectado a ${shortPeerId(result.peerId)}` });
        this.refreshNode(false);
      },
      error: (error: Error) => {
        this.connecting.set(false);
        this.peerStatus.set({ ok: false, text: error.message });
      },
    });
  }

  protected copy(value: string): void {
    navigator.clipboard?.writeText(value).then(() => {
      this.copied.set(value);
      setTimeout(() => this.copied.set(null), 1500);
    });
  }

  protected value(event: Event): string {
    return (event.target as HTMLInputElement | HTMLTextAreaElement).value;
  }
}

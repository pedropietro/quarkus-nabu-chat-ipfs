import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { App } from './app';
import { MessageView, NodeView } from './chat/chat-api';
import { ChatSocket } from './chat/chat-socket';

const NODE: NodeView = {
  peerId: '12D3KooWAppNodePeerId',
  nickname: null,
  addresses: ['/ip4/192.168.0.10/tcp/4001/p2p/12D3KooWAppNodePeerId'],
  connectedPeers: 3,
  roomPeers: ['12D3KooWOtherPeer123456'],
};

describe('App', () => {
  let http: HttpTestingController;
  const messages = signal<MessageView[]>([]);

  beforeEach(async () => {
    localStorage.clear();
    messages.set([]);
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: ChatSocket, useValue: { messages, connected: signal(true) } },
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function render(node: NodeView = NODE) {
    const fixture = TestBed.createComponent(App);
    http.expectOne('/api/node').flush(node);
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  it('shows the node identity and the room peers', async () => {
    const fixture = await render();
    const page = fixture.nativeElement as HTMLElement;

    expect(page.querySelector('[data-testid="peer-id"]')?.textContent).toContain(NODE.peerId);
    expect(page.querySelector('[data-testid="room-peers"]')?.textContent).toContain(
      '12D3KooWOtherPeer123456',
    );
    expect(page.querySelector('.status')?.textContent).toContain('1 peer na sala');
  });

  it('shows messages with nickname, short Peer ID and own messages apart', async () => {
    const fixture = await render();
    messages.set([
      {
        id: 'a/1',
        peerId: '12D3KooWOtherPeer123456',
        nickname: 'Beto',
        text: 'oi',
        sentAt: '2026-12-13T12:00:00Z',
        own: false,
      },
      {
        id: 'b/1',
        peerId: NODE.peerId,
        nickname: null,
        text: 'olá',
        sentAt: '2026-12-13T12:01:00Z',
        own: true,
      },
    ]);
    fixture.detectChanges();

    const items = (fixture.nativeElement as HTMLElement).querySelectorAll('.message');
    expect(items.length).toBe(2);
    expect(items[0].textContent).toContain('Beto');
    expect(items[0].textContent).toContain('…123456');
    expect(items[1].classList).toContain('own');
    expect(items[1].textContent).toContain('Você');
  });

  it('sends a message and clears the box', async () => {
    const fixture = await render();
    const page = fixture.nativeElement as HTMLElement;
    const box = page.querySelector('textarea') as HTMLTextAreaElement;
    box.value = 'bom dia';
    box.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    (page.querySelector('.composer') as HTMLFormElement).dispatchEvent(new Event('submit'));

    const request = http.expectOne('/api/messages');
    expect(request.request.body).toEqual({ text: 'bom dia' });
    request.flush({
      id: 'x',
      peerId: NODE.peerId,
      nickname: null,
      text: 'bom dia',
      sentAt: '',
      own: true,
    });
    fixture.detectChanges();
    expect(box.value).toBe('');
  });

  it('shows why a peer could not be reached', async () => {
    const fixture = await render();
    const page = fixture.nativeElement as HTMLElement;
    const input = page.querySelector('#multiaddr') as HTMLInputElement;
    input.value = '/ip4/10.0.0.1/tcp/4001/p2p/12D3KooWX';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    (input.form as HTMLFormElement).dispatchEvent(new Event('submit'));

    http
      .expectOne('/api/peers')
      .flush(
        { message: 'Não foi possível conectar ao peer.' },
        { status: 502, statusText: 'Bad Gateway' },
      );
    fixture.detectChanges();
    expect(page.textContent).toContain('Não foi possível conectar ao peer.');
  });

  it('restores the nickname saved in the browser', async () => {
    localStorage.setItem('nabu-chat.nickname', 'Ana');
    const fixture = await render();

    const request = http.expectOne('/api/nickname');
    expect(request.request.body).toEqual({ nickname: 'Ana' });
    request.flush({ nickname: 'Ana' });
    fixture.detectChanges();
    expect(
      ((fixture.nativeElement as HTMLElement).querySelector('#nickname') as HTMLInputElement).value,
    ).toBe('Ana');
  });
});

import { expect, test, type APIRequestContext, type Browser, type Page } from '@playwright/test';
import { nodeA, nodeB } from '../playwright.config';

type NodeView = { peerId: string; addresses: string[]; roomPeers: string[] };

// Which page to drive: the Angular UI at / or the Renarde page at /v2 while both exist.
const uiPath = process.env.NABU_CHAT_E2E_PATH ?? '/';
const urlA = `http://localhost:${nodeA.http}`;
const urlB = `http://localhost:${nodeB.http}`;

async function nodeInfo(request: APIRequestContext, baseUrl: string): Promise<NodeView> {
  const response = await request.get(`${baseUrl}/api/node`);
  expect(response.ok()).toBeTruthy();
  return response.json();
}

/** Opens a node's UI in its own browser context, so each "user" has their own localStorage. */
async function openUi(browser: Browser, baseUrl: string): Promise<Page> {
  const context = await browser.newContext({ baseURL: baseUrl });
  const page = await context.newPage();
  await page.goto(uiPath);
  await expect(page.getByTestId('peer-id')).toBeVisible();
  // The room status shows once the WebSocket is open. Messages sent before that are not replayed,
  // so tests must not send anything until then.
  await expect(page.getByText(/\d+ peers? na sala/)).toBeVisible();
  return page;
}

async function setNickname(page: Page, nickname: string) {
  await page.getByLabel('Apelido').fill(nickname);
  await page.getByRole('button', { name: 'Salvar' }).click();
}

function messages(page: Page) {
  return page.getByTestId('messages').locator('li.message');
}

// The two nodes live for the whole run, so these steps build on each other.
test.describe.configure({ mode: 'serial' });

test.describe('two nodes chatting through the UI', () => {
  let a: NodeView;
  let b: NodeView;
  let pageA: Page;
  let pageB: Page;

  test.beforeAll(async ({ browser, request }) => {
    a = await nodeInfo(request, urlA);
    b = await nodeInfo(request, urlB);
    pageA = await openUi(browser, urlA);
    pageB = await openUi(browser, urlB);
  });

  test.afterAll(async () => {
    await pageA?.context().close();
    await pageB?.context().close();
  });

  test('shows the node identity and no messages yet', async () => {
    await expect(pageA.getByTestId('peer-id')).toHaveText(a.peerId);
    await expect(pageA.getByText(`/p2p/${a.peerId}`).first()).toBeVisible();
    await expect(pageA.getByText('As mensagens aparecem aqui.', { exact: false })).toBeVisible();
  });

  test('rejects an invalid address', async () => {
    await pageA.getByLabel('Multiaddr').fill('isto não é um endereço');
    await pageA.getByRole('button', { name: 'Conectar' }).click();
    await expect(pageA.getByText('Multiaddr inválido', { exact: false })).toBeVisible();
  });

  // Nodes on the same machine may already have found each other on the local network; pasting the
  // address must work either way.
  test('connects A to B by pasting B’s address', async () => {
    // Any of B's IPv4 addresses is on this machine; prefer loopback when B lists it.
    const address =
      b.addresses.find((addr) => addr.startsWith('/ip4/127.0.0.1/')) ??
      b.addresses.find((addr) => addr.startsWith('/ip4/'));
    expect(address, `B lists an IPv4 address: ${b.addresses.join(', ')}`).toBeDefined();

    await pageA.getByLabel('Multiaddr').fill(address!);
    await pageA.getByRole('button', { name: 'Conectar' }).click();
    await expect(pageA.getByText(`Conectado a`)).toBeVisible();

    await expect(pageA.getByTestId('room-peers')).toContainText(b.peerId);
    // B learns about A from the handshake and shows it on its next refresh.
    await expect(pageB.getByTestId('room-peers')).toContainText(a.peerId);
    await expect(pageA.getByText('1 peer na sala')).toBeVisible();
    await expect(pageB.getByText('1 peer na sala')).toBeVisible();
  });

  test('exchanges messages with nicknames', async () => {
    await setNickname(pageA, 'Ana');
    await setNickname(pageB, 'Beto');

    // A sends with Enter.
    await pageA.getByLabel('Mensagem').fill('Olá, Beto!');
    await pageA.getByLabel('Mensagem').press('Enter');
    await expect(pageA.getByLabel('Mensagem')).toHaveValue('');

    const fromAna = messages(pageB).filter({ hasText: 'Olá, Beto!' });
    await expect(fromAna).toContainText('Ana');
    await expect(fromAna).not.toHaveClass(/own/);
    await expect(messages(pageA).filter({ hasText: 'Olá, Beto!' })).toContainText('Você');

    // B answers with the button.
    await pageB.getByLabel('Mensagem').fill('Oi, Ana. Tudo certo por aqui.');
    await pageB.getByRole('button', { name: 'Enviar' }).click();

    const fromBeto = messages(pageA).filter({ hasText: 'Oi, Ana. Tudo certo por aqui.' });
    await expect(fromBeto).toContainText('Beto');
    await expect(messages(pageB).filter({ hasText: 'Oi, Ana.' })).toHaveClass(/own/);
  });

  test('keeps multi-line messages and does not send empty ones', async () => {
    const draft = pageA.getByLabel('Mensagem');
    await expect(pageA.getByRole('button', { name: 'Enviar' })).toBeDisabled();
    await draft.fill('   ');
    await expect(pageA.getByRole('button', { name: 'Enviar' })).toBeDisabled();

    await draft.fill('primeira linha');
    await draft.press('Shift+Enter');
    await draft.pressSequentially('segunda linha');
    await draft.press('Enter');

    const received = messages(pageB).filter({ hasText: 'primeira linha' });
    await expect(received).toContainText('segunda linha');
    await expect(received.locator('.text')).toHaveText('primeira linha\nsegunda linha');
  });

  test('remembers the nickname after a reload', async () => {
    await pageA.reload();
    await expect(pageA.getByLabel('Apelido')).toHaveValue('Ana');
    await expect(pageA.getByText(/\d+ peers? na sala/)).toBeVisible();
    await pageA.getByLabel('Mensagem').fill('voltei');
    await pageA.getByLabel('Mensagem').press('Enter');
    await expect(messages(pageB).filter({ hasText: 'voltei' })).toContainText('Ana');
  });

  test('has no history: a page opened later sees only new messages', async ({ browser }) => {
    const late = await openUi(browser, urlB);
    try {
      await expect(late.getByText('As mensagens aparecem aqui.', { exact: false })).toBeVisible();
      await pageA.getByLabel('Mensagem').fill('mensagem nova');
      await pageA.getByLabel('Mensagem').press('Enter');
      await expect(messages(late)).toHaveCount(1);
      await expect(messages(late)).toContainText('mensagem nova');
    } finally {
      await late.context().close();
    }
  });
});

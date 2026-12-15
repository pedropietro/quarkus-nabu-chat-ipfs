# Nabu Chat (Quarkus + IPFS)

**Português** · [English](README.en.md)

Chat público ponto a ponto que roda um nó IPFS embutido ([Peergos Nabu](https://github.com/Peergos/nabu)) dentro de uma aplicação Quarkus, através da extensão [quarkus-ipfs](https://github.com/pedropietro/quarkus-ipfs). A interface é renderizada no servidor pelo [Quarkus Renarde](https://github.com/quarkiverse/quarkus-renarde) com templates Qute e [htmx](https://htmx.org), sem build de frontend. Inspirado no [nabu-chat](https://github.com/Peergos/nabu-chat).

![Nabu Chat com duas instâncias conversando](docs/screenshot.png)

## Usar

1. Rode a aplicação (veja abaixo) e abra <http://localhost:8080>.
2. Se quiser, escolha um apelido. Ele fica salvo no navegador.
3. Para falar com alguém, copie um dos seus endereços e envie para a pessoa colar em **Conectar a um peer**, ou cole o endereço dela. Nós na mesma rede local se encontram sozinhos em até um minuto, e pela internet o DHT os encontra depois de alguns minutos (veja [Como os peers se encontram](#como-os-peers-se-encontram)).
4. Mensagens assinadas chegam a todos os peers da sala, inclusive aos que só estão ligados a você por outro peer.

## Rodar com Docker

Cada release publica a imagem `ghcr.io/pedropietro/quarkus-nabu-chat-ipfs` em duas variantes: `latest` (JVM) e `native` (executável nativo, sobe em milissegundos e usa uns 25 MB de memória):

```shell
docker run --rm -p 8080:8080 -p 4001:4001 -v nabu-chat:/data ghcr.io/pedropietro/quarkus-nabu-chat-ipfs:latest
```

Troque `:latest` por `:native` para usar a variante nativa. A porta 8080 serve a interface e a API; a 4001 é a do swarm libp2p, que outros peers precisam alcançar. A chave do nó fica no volume `/data`, então o Peer ID se mantém entre reinícios. Todas as variáveis da [configuração](#configuração) valem com `-e`.

### Dois nós com docker compose

O `compose.yaml` sobe dois nós, `ana` e `bruno`, que entram na mesma sala sozinhos: o segundo lê os endereços do primeiro em `/api/node` (`NABU_CHAT_DISCOVERY_NODES`), sem precisar copiar Peer ID.

```shell
./mvnw package
docker compose up --build
```

Abra <http://localhost:8081> e <http://localhost:8082> e converse entre as duas abas. Para os dois nós rodarem o executável nativo:

```shell
./mvnw package -Dnative -Dquarkus.native.container-build=true
NABU_CHAT_BUILD=native docker compose up --build
```

Para usar a imagem publicada em vez de construir: `NABU_CHAT_IMAGE=ghcr.io/pedropietro/quarkus-nabu-chat-ipfs:latest docker compose up --no-build`.

## Duas instâncias sem Docker

Para testar duas instâncias na mesma máquina:

```shell
./mvnw package
NABU_CHAT_IDENTITY_FILE=/tmp/a.key NABU_CHAT_SWARM_PORT=4101 QUARKUS_HTTP_PORT=8081 java -jar target/quarkus-app/quarkus-run.jar
NABU_CHAT_IDENTITY_FILE=/tmp/b.key NABU_CHAT_SWARM_PORT=4102 QUARKUS_HTTP_PORT=8082 java -jar target/quarkus-app/quarkus-run.jar
```

### Executável nativo

```shell
./mvnw package -Dnative -Dquarkus.native.container-build=true
./target/quarkus-nabu-chat-ipfs-*-runner
```

Com `-Dquarkus.native.container-build=true`, o executável é compilado dentro da imagem do Mandrel pelo Docker ou Podman, sem instalar GraalVM. O resultado roda em Linux x86-64.

Abra <http://localhost:8081> e <http://localhost:8082>, copie um endereço `/ip4/127.0.0.1/...` de uma e cole na outra.

## Como funciona

- **Identidade**: o Peer ID do nó embutido é a identidade no chat. A chave fica em `~/.nabu-chat/identity.key` (criada no primeiro uso, só o dono lê), então o Peer ID não muda entre reinícios. O apelido é opcional e vai assinado junto com a mensagem; como apelidos não são únicos, a interface mostra os dois.
- **Sala pública**: as mensagens viajam como requisições HTTP sobre streams libp2p, pelo protocolo `/http` do Nabu, como no nabu-chat da Peergos. Cada mensagem é assinada com a chave do autor e enviada a todos os peers da sala. Quem recebe uma mensagem nova confere a assinatura, mostra e repassa aos seus outros peers, então ela atravessa a rede mesmo quando o autor não está ligado a todos. Cada nó lembra os ids recentes para descartar duplicatas, e um contador de saltos limita o repasse.
- **Sem histórico**: nada é gravado. Quem entra na sala só vê as mensagens enviadas a partir dali.
- **Interface**: a página é montada no servidor (`templates/Chat/index.html`). Os formulários de apelido, conexão e envio usam htmx e recebem de volta só o trecho que muda; sem JavaScript, continuam funcionando com redirecionamento. As mensagens novas chegam por SSE (`GET /messages`), já em HTML. Um `chat.js` pequeno cuida de atalhos de teclado, botões de copiar e da hora no fuso do navegador. O apelido fica num cookie para voltar quando o nó reinicia.
- **Descoberta de peers**: veja a seção abaixo.

## Como os peers se encontram

Um nó entra na sala quando está conectado por libp2p a outro nó de chat. A cada 15 segundos ele cumprimenta os peers conectados (`/nabu-chat/v1/hello`); os que respondem como nós de chat entram na sala, os outros (nós IPFS comuns) são ignorados. Há quatro jeitos de chegar a essa conexão:

| Jeito | Alcance | Precisa configurar? |
| --- | --- | --- |
| mDNS | mesma rede local | não |
| DHT do IPFS | internet | não, mas o nó precisa ser alcançável |
| Endereço manual | qualquer rede que alcance o nó | colar o multiaddr ou `NABU_CHAT_DISCOVERY_PEERS` |
| URL de outro nó | quem alcança a API HTTP do outro nó | `NABU_CHAT_DISCOVERY_NODES` |

- **mDNS (rede local)**: o Nabu anuncia e procura nós pelo serviço `_ipfs-discovery._udp.local.` (multicast UDP na porta 5353) a cada minuto e conecta aos que encontra. Dois nós na mesma rede, ou na mesma máquina, se encontram sozinhos em até um minuto, sem DHT e sem bootstrap. Isso vem do Nabu e não pode ser desligado pela configuração. Redes que bloqueiam multicast, como muitas redes corporativas, de hotel ou VPNs, impedem essa descoberta.
- **DHT do IPFS**: com `NABU_CHAT_DISCOVERY_DHT_ENABLED=true` (padrão), o nó entra no DHT público pelos nós de bootstrap do IPFS. A cada `NABU_CHAT_DISCOVERY_DHT_INTERVAL` (padrão 1 minuto), ele se anuncia como provedor de um CID fixo de encontro (derivado de `nabu-chat/public/v1`) e conecta aos outros provedores que encontrar. O anúncio leva os endereços IPv4 locais do nó e os de `NABU_CHAT_DISCOVERY_ANNOUNCE`. A primeira descoberta pode levar alguns minutos.
- **Endereço manual**: em **Conectar a um peer**, cole um endereço que outra pessoa copiou de **Seus endereços** (`/ip4/…/tcp/…/p2p/<peer id>`). Para conectar sempre ao iniciar, liste os endereços em `NABU_CHAT_DISCOVERY_PEERS`.
- **URL de outro nó**: `NABU_CHAT_DISCOVERY_NODES=http://outro-no:8080` lê os endereços em `/api/node` do outro nó ao iniciar e conecta. Serve para nós que sobem juntos, como no docker compose, quando ninguém conhece o Peer ID de antemão.

Não é preciso estar ligado a todos: as mensagens são repassadas de peer em peer, então basta cada nó estar conectado a pelo menos um nó da sala.

### Conectar pela internet

Na mesma rede local tudo funciona sem configuração. Entre redes diferentes, o que importa é se um dos lados consegue abrir uma conexão TCP com a porta do swarm do outro (`NABU_CHAT_SWARM_PORT`, padrão 4001):

1. **Pelo menos um nó alcançável.** Em um servidor com IP público, libere a porta TCP do swarm no firewall. Em casa, atrás de um roteador, encaminhe essa porta para a máquina do nó.
2. **Anuncie o endereço público.** O nó só conhece os próprios IPs locais. Informe o público para ele aparecer em **Seus endereços** e no DHT: `NABU_CHAT_DISCOVERY_ANNOUNCE=/ip4/203.0.113.7/tcp/4001`. Com Docker, publique a porta com `-p 4001:4001`.
3. **Conecte.** Quem está atrás de NAT cola o endereço público do nó alcançável, ou espera o DHT achá-lo. Como as mensagens são repassadas, um único nó alcançável já serve de ponto de encontro para vários nós atrás de NAT.

O Nabu também traz AutoNAT, circuit relay v2 e DCUtR (hole punching), que em princípio permitem conexões entre dois nós atrás de NAT sem abrir portas. Isso não foi testado com este app; o caminho garantido é ter um nó alcançável.

A porta HTTP (8080) não precisa ficar exposta para os peers: ela serve a interface e a API, que não têm autenticação. Deixe-a acessível só para você.

## Requisitos

- Java 25

Node.js não é necessário para compilar: o htmx vem como dependência Maven ([mvnpm](https://mvnpm.org)). Ele só é usado pelos testes e2e.

As dependências libp2p do Nabu vêm do [JitPack](https://jitpack.io), já declarado no `pom.xml`.

## Rodar em modo dev

```shell
./mvnw quarkus:dev
```

Abra <http://localhost:8080>. Mudanças nos templates Qute, no CSS e no `chat.js` (em `src/main/resources`) aparecem ao recarregar a página.

## Empacotar e rodar

```shell
./mvnw package
java -jar target/quarkus-app/quarkus-run.jar
```

## Configuração

| Variável | Padrão | O que faz |
| --- | --- | --- |
| `NABU_CHAT_SWARM_PORT` | `4001` | Porta TCP em que o nó IPFS aceita conexões de outros peers. |
| `NABU_CHAT_IDENTITY_FILE` | `~/.nabu-chat/identity.key` | Arquivo com a chave do nó. Use um arquivo por instância ao rodar várias na mesma máquina. |
| `NABU_CHAT_IDENTITY_PERSIST` | `true` | `false` gera uma identidade nova a cada início. |
| `NABU_CHAT_NICKNAME` | (nenhum) | Apelido inicial. |
| `NABU_CHAT_DISCOVERY_PEERS` | (nenhum) | Multiaddrs separados por vírgula para conectar ao iniciar. |
| `NABU_CHAT_DISCOVERY_NODES` | (nenhum) | URLs de outros nós (`http://host:8080`) separadas por vírgula. Ao iniciar, lê os endereços de cada um em `/api/node` e conecta, tentando de novo até `NABU_CHAT_DISCOVERY_NODES_TIMEOUT` (padrão `2m`). |
| `NABU_CHAT_DISCOVERY_ANNOUNCE` | (nenhum) | Endereços que outros nós devem usar, separados por vírgula, como `/ip4/203.0.113.7/tcp/4001` (IP público com a porta do swarm aberta). Aparecem primeiro em **Seus endereços** e vão no anúncio do DHT. |
| `NABU_CHAT_DISCOVERY_DHT_ENABLED` | `true` | Anuncia e procura nós de chat no DHT do IPFS. |
| `NABU_CHAT_DISCOVERY_DHT_INTERVAL` | `1m` | Intervalo entre anúncios e buscas no DHT. |

As demais opções do nó seguem as chaves `quarkus.ipfs.*` da extensão.

## Endpoints

| Caminho | Descrição |
| --- | --- |
| `GET /api/node` | Peer ID, apelido, endereços para compartilhar, conexões e peers na sala. |
| `POST /api/messages` | Envia `{"text": "..."}` para a sala. |
| `PUT /api/nickname` | Troca o apelido: `{"nickname": "..."}` (vazio ou `null` remove). |
| `POST /api/peers` | Conecta a `{"multiaddr": "/ip4/.../p2p/<peer id>"}`. |
| `WS /ws/chat` | Mensagens novas, enviadas e recebidas, em JSON. |
| `GET /q/health` | Health check, incluindo o estado do nó IPFS. |

A página usa rotas próprias (`/`, `/status`, `/peers`, `/nickname`, `/connect`, `/send` e o SSE `/messages`), com token CSRF nos formulários. A API JSON acima não muda e não pede token.

## Testes

```shell
./mvnw verify                                  # backend, página e empacotamento
./mvnw verify -Dnative -Dquarkus.native.container-build=true  # testes *IT contra o executável nativo
```

### Testes e2e

Em `e2e/`, o [Playwright](https://playwright.dev) sobe dois nós e conversa entre eles pela interface no Chromium: conectar colando o endereço, apelidos, mensagens nos dois sentidos, várias linhas, validações e ausência de histórico.

```shell
./mvnw package
cd e2e
npm ci
npx playwright install chromium
npx playwright test
```

Para rodar contra o executável nativo: `NABU_CHAT_E2E_APP=../target/quarkus-nabu-chat-ipfs-1.0.0-SNAPSHOT-runner npx playwright test`. Os nós usam as portas 8181/8182 (HTTP) e 4181/4182 (swarm).

## Publicar uma versão

Criar uma tag `vX.Y.Z` dispara `.github/workflows/release.yml`: roda os testes, publica as imagens `ghcr.io/pedropietro/quarkus-nabu-chat-ipfs:X.Y.Z` (e `latest`) e `:X.Y.Z-native` (e `native`) e cria a release no GitHub com `quarkus-nabu-chat-ipfs-X.Y.Z.zip` (rode com `java -jar quarkus-nabu-chat-ipfs-X.Y.Z/quarkus-run.jar`) e o executável nativo `quarkus-nabu-chat-ipfs-X.Y.Z-linux-x86_64`.

```shell
git tag v1.0.0 && git push origin v1.0.0
```

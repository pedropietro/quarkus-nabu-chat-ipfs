# Nabu Chat (Quarkus + IPFS)

[Português](README.md) · **English**

Public peer-to-peer chat that runs an embedded IPFS node ([Peergos Nabu](https://github.com/Peergos/nabu)) inside a Quarkus application, through the [quarkus-ipfs](https://github.com/pedropietro/quarkus-ipfs) extension. The UI is an Angular app served by [Quarkus Quinoa](https://github.com/quarkiverse/quarkus-quinoa). Inspired by [nabu-chat](https://github.com/Peergos/nabu-chat).

![Nabu Chat with two instances talking](docs/screenshot.png)

The UI text is in Brazilian Portuguese.

## Use

1. Run the application (see below) and open <http://localhost:8080>.
2. Pick a nickname if you like. It is saved in the browser.
3. To talk to someone, copy one of your addresses and send it to them to paste into **Conectar a um peer** (connect to a peer), or paste theirs. With the DHT on, chat nodes also find each other on their own after a few minutes.
4. Signed messages reach every peer in the room, including those only linked to you through another peer.

## Run with Docker

Each release publishes the image `ghcr.io/pedropietro/quarkus-nabu-chat-ipfs` in two flavours: `latest` (JVM) and `native` (native executable, starts in milliseconds and uses about 25 MB of memory):

```shell
docker run --rm -p 8080:8080 -p 4001:4001 -v nabu-chat:/data ghcr.io/pedropietro/quarkus-nabu-chat-ipfs:latest
```

Replace `:latest` with `:native` for the native flavour. Port 8080 serves the UI and the API; 4001 is the libp2p swarm port that other peers need to reach. The node key lives in the `/data` volume, so the Peer ID survives restarts. Every variable under [Configuration](#configuration) can be passed with `-e`.

### Two nodes with docker compose

`compose.yaml` starts two nodes, `ana` and `bruno`, that join the same room by themselves: the second reads the first one's addresses from `/api/node` (`NABU_CHAT_DISCOVERY_NODES`), so no Peer ID has to be copied.

```shell
./mvnw package
docker compose up --build
```

Open <http://localhost:8081> and <http://localhost:8082> and chat between the two tabs. To run the native executable in both nodes:

```shell
./mvnw package -Dnative -Dquarkus.native.container-build=true
NABU_CHAT_BUILD=native docker compose up --build
```

To use the published image instead of building it: `NABU_CHAT_IMAGE=ghcr.io/pedropietro/quarkus-nabu-chat-ipfs:latest docker compose up --no-build`.

## Two instances without Docker

To try two instances on the same machine:

```shell
./mvnw package
NABU_CHAT_IDENTITY_FILE=/tmp/a.key NABU_CHAT_SWARM_PORT=4101 QUARKUS_HTTP_PORT=8081 java -jar target/quarkus-app/quarkus-run.jar
NABU_CHAT_IDENTITY_FILE=/tmp/b.key NABU_CHAT_SWARM_PORT=4102 QUARKUS_HTTP_PORT=8082 java -jar target/quarkus-app/quarkus-run.jar
```

### Native executable

```shell
./mvnw package -Dnative -Dquarkus.native.container-build=true
./target/quarkus-nabu-chat-ipfs-*-runner
```

With `-Dquarkus.native.container-build=true`, Docker or Podman compiles the executable inside the Mandrel image, so no GraalVM install is needed. The result runs on Linux x86-64.

Open <http://localhost:8081> and <http://localhost:8082>, copy an `/ip4/127.0.0.1/...` address from one and paste it into the other.

## How it works

- **Identity**: the embedded node's Peer ID is the chat identity. The key is kept in `~/.nabu-chat/identity.key` (created on first use, readable by the owner only), so the Peer ID does not change across restarts. The nickname is optional and signed with the message; since nicknames are not unique, the UI shows both.
- **Public room**: messages travel as HTTP requests over libp2p streams, through Nabu's `/http` protocol, as in Peergos' nabu-chat. Each message is signed with the author's key and sent to every peer in the room. A node that receives a new message checks the signature, shows it and relays it to its other peers, so it crosses the network even when the author is not linked to everyone. Each node remembers recent ids to drop duplicates, and a hop counter limits relaying.
- **No history**: nothing is stored. Someone joining the room only sees messages sent from then on.
- **Peer discovery**:
  - *Manual*: connect to a multiaddr (`/ip4/…/tcp/…/p2p/<peer id>`) someone shared, or list peers in `NABU_CHAT_DISCOVERY_PEERS`.
  - *Known nodes*: list another node's HTTP URL in `NABU_CHAT_DISCOVERY_NODES`; its address is read from its API. Handy when nodes start together, as in docker compose.
  - *DHT*: each node announces itself in the IPFS DHT as a provider of a fixed rendezvous CID (derived from `nabu-chat/public/v1`) and dials the other providers it finds. The lookup walks the DHT to the peers closest to that key, where the announcements are kept.

## Requirements

- Java 25
- Node.js 22.22+ or 24.15+ (Quinoa installs the frontend dependencies itself)

Nabu's libp2p dependencies come from [JitPack](https://jitpack.io), already declared in `pom.xml`.

## Dev mode

```shell
./mvnw quarkus:dev
```

Open <http://localhost:8080>. Quinoa starts the Angular dev server along with Quarkus.

## Package and run

```shell
./mvnw package
java -jar target/quarkus-app/quarkus-run.jar
```

## Configuration

| Variable | Default | What it does |
| --- | --- | --- |
| `NABU_CHAT_SWARM_PORT` | `4001` | TCP port where the IPFS node accepts connections from other peers. |
| `NABU_CHAT_IDENTITY_FILE` | `~/.nabu-chat/identity.key` | File holding the node key. Use one file per instance when running several on one machine. |
| `NABU_CHAT_IDENTITY_PERSIST` | `true` | `false` creates a new identity on every start. |
| `NABU_CHAT_NICKNAME` | (none) | Initial nickname. |
| `NABU_CHAT_DISCOVERY_PEERS` | (none) | Comma-separated multiaddrs to dial at startup. |
| `NABU_CHAT_DISCOVERY_NODES` | (none) | Comma-separated URLs of other nodes (`http://host:8080`). At startup, reads each one's addresses from `/api/node` and connects, retrying for up to `NABU_CHAT_DISCOVERY_NODES_TIMEOUT` (default `2m`). |
| `NABU_CHAT_DISCOVERY_DHT_ENABLED` | `true` | Announce and look for chat nodes in the IPFS DHT. |
| `NABU_CHAT_DISCOVERY_DHT_INTERVAL` | `1m` | Time between DHT announcements and lookups. |

Other node options follow the extension's `quarkus.ipfs.*` keys.

## Endpoints

| Path | Description |
| --- | --- |
| `GET /api/node` | Peer ID, nickname, shareable addresses, connections and peers in the room. |
| `POST /api/messages` | Sends `{"text": "..."}` to the room. |
| `PUT /api/nickname` | Changes the nickname: `{"nickname": "..."}` (empty or `null` removes it). |
| `POST /api/peers` | Connects to `{"multiaddr": "/ip4/.../p2p/<peer id>"}`. |
| `WS /ws/chat` | New messages, sent and received, as JSON. |
| `GET /q/health` | Health check, including the IPFS node state. |

## Tests

```shell
./mvnw verify                                     # backend and packaging
(cd src/main/webui && npm test -- --watch=false)  # Angular UI
./mvnw verify -Dnative -Dquarkus.native.container-build=true  # *IT tests against the native executable
```

### End-to-end tests

In `e2e/`, [Playwright](https://playwright.dev) starts two nodes and chats between them through the UI in Chromium: connecting by pasting the address, nicknames, messages both ways, multi-line text, validation and the absence of history.

```shell
./mvnw package
cd e2e
npm ci
npx playwright install chromium
npx playwright test
```

To run them against the native executable: `NABU_CHAT_E2E_APP=../target/quarkus-nabu-chat-ipfs-1.0.0-SNAPSHOT-runner npx playwright test`. The nodes use ports 8181/8182 (HTTP) and 4181/4182 (swarm).

## Publishing a version

Pushing a `vX.Y.Z` tag runs `.github/workflows/release.yml`: it runs the tests, publishes the images `ghcr.io/pedropietro/quarkus-nabu-chat-ipfs:X.Y.Z` (and `latest`) and `:X.Y.Z-native` (and `native`), and creates the GitHub release with `nabu-chat-X.Y.Z.zip` (run it with `java -jar nabu-chat-X.Y.Z/quarkus-run.jar`) and the native executable `nabu-chat-X.Y.Z-linux-x86_64` attached.

```shell
git tag v1.0.0 && git push origin v1.0.0
```

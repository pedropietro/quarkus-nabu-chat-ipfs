# Nabu Chat (Quarkus + IPFS)

[Português](README.md) · **English**

Public peer-to-peer chat that runs an embedded IPFS node ([Peergos Nabu](https://github.com/Peergos/nabu)) inside a Quarkus application, through the [quarkus-ipfs](https://github.com/pedropietro/quarkus-ipfs) extension. The UI is rendered on the server by [Quarkus Renarde](https://github.com/quarkiverse/quarkus-renarde) with Qute templates and [htmx](https://htmx.org), with no frontend build. Inspired by [nabu-chat](https://github.com/Peergos/nabu-chat).

![Nabu Chat with two instances talking](docs/screenshot.png)

The UI text is in Brazilian Portuguese.

## Use

1. Run the application (see below) and open <http://localhost:8080>.
2. Pick a nickname if you like. It is saved in the browser.
3. To talk to someone, copy one of your addresses and send it to them to paste into **Conectar a um peer** (connect to a peer), or paste theirs. Nodes on the same local network find each other on their own within a minute, and over the internet the DHT finds them after a few minutes (see [How peers find each other](#how-peers-find-each-other)).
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
- **UI**: the page is built on the server (`templates/Chat/index.html`). The nickname, connect and send forms use htmx and get back only the part that changes; without JavaScript they still work through redirects. New messages arrive over SSE (`GET /messages`), already as HTML. A small `chat.js` handles keyboard shortcuts, copy buttons and times in the browser's time zone. The nickname is kept in a cookie so it comes back when the node restarts.
- **Peer discovery**: see the section below.

## How peers find each other

A node joins the room once it has a libp2p connection to another chat node. Every 15 seconds it greets its connected peers (`/nabu-chat/v1/hello`); those that answer as chat nodes join the room, the others (plain IPFS nodes) are ignored. There are four ways to get that connection:

| Way | Reach | Setup |
| --- | --- | --- |
| mDNS | same local network | none |
| IPFS DHT | internet | none, but the node must be reachable |
| Manual address | any network that can reach the node | paste the multiaddr or set `NABU_CHAT_DISCOVERY_PEERS` |
| Another node's URL | whoever reaches the other node's HTTP API | `NABU_CHAT_DISCOVERY_NODES` |

- **mDNS (local network)**: Nabu announces and looks for nodes through the `_ipfs-discovery._udp.local.` service (UDP multicast on port 5353) every minute and dials the ones it finds. Two nodes on the same network, or on the same machine, find each other within a minute, with no DHT and no bootstrap. This comes from Nabu and cannot be turned off through configuration. Networks that block multicast, such as many corporate or hotel networks and VPNs, prevent it.
- **IPFS DHT**: with `NABU_CHAT_DISCOVERY_DHT_ENABLED=true` (the default), the node joins the public DHT through the IPFS bootstrap nodes. Every `NABU_CHAT_DISCOVERY_DHT_INTERVAL` (1 minute by default) it announces itself as a provider of a fixed rendezvous CID (derived from `nabu-chat/public/v1`) and dials the other providers it finds. The announcement carries the node's local IPv4 addresses and those in `NABU_CHAT_DISCOVERY_ANNOUNCE`. The first discovery can take a few minutes.
- **Manual address**: in **Conectar a um peer** (connect to a peer), paste an address someone copied from **Seus endereços** (your addresses), `/ip4/…/tcp/…/p2p/<peer id>`. To always connect at startup, list the addresses in `NABU_CHAT_DISCOVERY_PEERS`.
- **Another node's URL**: `NABU_CHAT_DISCOVERY_NODES=http://other-node:8080` reads the addresses from the other node's `/api/node` at startup and connects. Meant for nodes that start together, as in docker compose, when nobody knows the Peer ID beforehand.

Nodes need not be linked to everyone: messages are relayed from peer to peer, so each node only needs a connection to one node in the room.

### Connecting over the internet

On the same local network everything works with no setup. Across networks, what matters is whether one side can open a TCP connection to the other's swarm port (`NABU_CHAT_SWARM_PORT`, 4001 by default):

1. **At least one reachable node.** On a server with a public IP, open the swarm TCP port in the firewall. At home, behind a router, forward that port to the node's machine.
2. **Announce the public address.** The node only knows its own local IPs. Give it the public one so it shows in **Seus endereços** and in the DHT: `NABU_CHAT_DISCOVERY_ANNOUNCE=/ip4/203.0.113.7/tcp/4001`. With Docker, publish the port with `-p 4001:4001`.
3. **Connect.** Nodes behind NAT paste the reachable node's public address, or wait for the DHT to find it. Since messages are relayed, a single reachable node is enough as a meeting point for many nodes behind NAT.

Nabu also ships AutoNAT, circuit relay v2 and DCUtR (hole punching), which in principle allow connections between two nodes behind NAT without opening ports. This has not been tested with this app; the reliable way is to have one reachable node.

The HTTP port (8080) does not need to be exposed to peers: it serves the UI and the API, which have no authentication. Keep it reachable by you only.

## Requirements

- Java 25

Node.js is not needed to build: htmx comes as a Maven dependency ([mvnpm](https://mvnpm.org)). Only the end-to-end tests use it.

Nabu's libp2p dependencies come from [JitPack](https://jitpack.io), already declared in `pom.xml`.

## Dev mode

```shell
./mvnw quarkus:dev
```

Open <http://localhost:8080>. Changes to the Qute templates, the CSS and `chat.js` (under `src/main/resources`) show up when you reload the page.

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
| `NABU_CHAT_DISCOVERY_ANNOUNCE` | (none) | Comma-separated addresses other nodes should dial, such as `/ip4/203.0.113.7/tcp/4001` (public IP with the swarm port open). Shown first in **Seus endereços** and included in the DHT announcement. |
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

The page has its own routes (`/`, `/status`, `/peers`, `/nickname`, `/connect`, `/send` and the `/messages` SSE stream), with a CSRF token in its forms. The JSON API above is unchanged and needs no token.

## Tests

```shell
./mvnw verify                                     # backend, page and packaging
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

Pushing a `vX.Y.Z` tag runs `.github/workflows/release.yml`: it runs the tests, publishes the images `ghcr.io/pedropietro/quarkus-nabu-chat-ipfs:X.Y.Z` (and `latest`) and `:X.Y.Z-native` (and `native`), and creates the GitHub release with `quarkus-nabu-chat-ipfs-X.Y.Z.zip` (run it with `java -jar quarkus-nabu-chat-ipfs-X.Y.Z/quarkus-run.jar`) and the native executable `quarkus-nabu-chat-ipfs-X.Y.Z-linux-x86_64` attached.

```shell
git tag v1.0.0 && git push origin v1.0.0
```

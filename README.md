# Nabu Chat (Quarkus + IPFS)

**Português** · [English](README.en.md)

Chat público ponto a ponto que roda um nó IPFS embutido ([Peergos Nabu](https://github.com/Peergos/nabu)) dentro de uma aplicação Quarkus, através da extensão [quarkus-ipfs](https://github.com/pedropietro/quarkus-ipfs). A interface é um app Angular servido pelo [Quarkus Quinoa](https://github.com/quarkiverse/quarkus-quinoa). Inspirado no [nabu-chat](https://github.com/Peergos/nabu-chat).

![Nabu Chat com duas instâncias conversando](docs/screenshot.png)

## Usar

1. Rode a aplicação (veja abaixo) e abra <http://localhost:8080>.
2. Se quiser, escolha um apelido. Ele fica salvo no navegador.
3. Para falar com alguém, copie um dos seus endereços e envie para a pessoa colar em **Conectar a um peer**, ou cole o endereço dela. Com o DHT ligado, nós de chat também se encontram sozinhos depois de alguns minutos.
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
- **Descoberta de peers**:
  - *Manual*: conectar a um multiaddr (`/ip4/…/tcp/…/p2p/<peer id>`) que alguém compartilhou, ou listar peers em `NABU_CHAT_DISCOVERY_PEERS`.
  - *Nós conhecidos*: listar em `NABU_CHAT_DISCOVERY_NODES` a URL HTTP de outro nó; o endereço é lido da API dele. Útil quando os nós sobem juntos, como no docker compose.
  - *DHT*: cada nó se anuncia no DHT do IPFS como provedor de um CID fixo de encontro (derivado de `nabu-chat/public/v1`) e conecta aos outros provedores que encontra. A busca percorre o DHT até os peers mais próximos dessa chave, onde os anúncios ficam guardados.

## Requisitos

- Java 25
- Node.js 22.22+ ou 24.15+ (o Quinoa instala as dependências do frontend sozinho)

As dependências libp2p do Nabu vêm do [JitPack](https://jitpack.io), já declarado no `pom.xml`.

## Rodar em modo dev

```shell
./mvnw quarkus:dev
```

Abra <http://localhost:8080>. O Quinoa sobe o servidor de desenvolvimento do Angular junto com o Quarkus.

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

## Testes

```shell
./mvnw verify                                  # backend e empacotamento
(cd src/main/webui && npm test -- --watch=false)  # interface Angular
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

Criar uma tag `vX.Y.Z` dispara `.github/workflows/release.yml`: roda os testes, publica as imagens `ghcr.io/pedropietro/quarkus-nabu-chat-ipfs:X.Y.Z` (e `latest`) e `:X.Y.Z-native` (e `native`) e cria a release no GitHub com `nabu-chat-X.Y.Z.zip` (rode com `java -jar nabu-chat-X.Y.Z/quarkus-run.jar`) e o executável nativo `nabu-chat-X.Y.Z-linux-x86_64`.

```shell
git tag v1.0.0 && git push origin v1.0.0
```

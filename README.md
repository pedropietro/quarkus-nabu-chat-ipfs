# Nabu Chat (Quarkus + IPFS)

Chat público ponto a ponto que roda um nó IPFS embutido ([Peergos Nabu](https://github.com/Peergos/nabu)) dentro de uma aplicação Quarkus, através da extensão [quarkus-ipfs](https://github.com/pedropietro/quarkus-ipfs). A interface é um app Angular servido pelo [Quarkus Quinoa](https://github.com/quarkiverse/quarkus-quinoa). Inspirado no [nabu-chat](https://github.com/Peergos/nabu-chat).

> Em construção. O núcleo P2P do chat já funciona (sala pública, mensagens assinadas, descoberta de peers), mas a interface ainda só mostra o estado do nó. A API e a tela do chat chegam no próximo passo.

## Como funciona

- **Identidade**: o Peer ID do nó embutido é a identidade no chat. A chave fica em `~/.nabu-chat/identity.key` (criada no primeiro uso, só o dono lê), então o Peer ID não muda entre reinícios. O apelido é opcional e vai assinado junto com a mensagem; como apelidos não são únicos, a interface mostra os dois.
- **Sala pública**: as mensagens viajam como requisições HTTP sobre streams libp2p, pelo protocolo `/http` do Nabu, como no nabu-chat da Peergos. Cada mensagem é assinada com a chave do autor e enviada a todos os peers da sala. Quem recebe uma mensagem nova confere a assinatura, mostra e repassa aos seus outros peers, então ela atravessa a rede mesmo quando o autor não está ligado a todos. Cada nó lembra os ids recentes para descartar duplicatas, e um contador de saltos limita o repasse.
- **Sem histórico**: nada é gravado. Quem entra na sala só vê as mensagens enviadas a partir dali.
- **Descoberta de peers**:
  - *Manual*: conectar a um multiaddr (`/ip4/…/tcp/…/p2p/<peer id>`) que alguém compartilhou, ou listar peers em `NABU_CHAT_DISCOVERY_PEERS`.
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
| `NABU_CHAT_DISCOVERY_DHT_ENABLED` | `true` | Anuncia e procura nós de chat no DHT do IPFS. |
| `NABU_CHAT_DISCOVERY_DHT_INTERVAL` | `1m` | Intervalo entre anúncios e buscas no DHT. |

As demais opções do nó seguem as chaves `quarkus.ipfs.*` da extensão.

## Endpoints

| Caminho | Descrição |
| --- | --- |
| `GET /api/node` | Peer ID, endereços e peers conectados do nó local. |
| `GET /q/health` | Health check, incluindo o estado do nó IPFS. |

## Testes

```shell
./mvnw verify                                  # backend e empacotamento
(cd src/main/webui && npm test -- --watch=false)  # interface Angular
```

## Roteiro

1. Esqueleto do projeto ✓
2. Núcleo P2P do chat: protocolo próprio, mensagens assinadas e apelidos opcionais, descoberta manual e por DHT ✓
3. WebSocket, API REST e interface do chat
4. Imagens de container, docker-compose com dois nós e release

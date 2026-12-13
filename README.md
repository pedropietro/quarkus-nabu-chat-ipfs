# Nabu Chat (Quarkus + IPFS)

Chat público ponto a ponto que roda um nó IPFS embutido ([Peergos Nabu](https://github.com/Peergos/nabu)) dentro de uma aplicação Quarkus, através da extensão [quarkus-ipfs](https://github.com/pedropietro/quarkus-ipfs). A interface é um app Angular servido pelo [Quarkus Quinoa](https://github.com/quarkiverse/quarkus-quinoa). Inspirado no [nabu-chat](https://github.com/Peergos/nabu-chat).

> Em construção. Esta versão traz o esqueleto do projeto: o nó sobe junto com a aplicação e a interface mostra o Peer ID, os endereços e os peers conectados. O chat em si chega nas próximas etapas.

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

1. Esqueleto do projeto (esta etapa)
2. Núcleo P2P do chat: protocolo libp2p próprio, mensagens assinadas e apelidos opcionais, descoberta manual e por DHT
3. WebSocket, API REST e interface do chat
4. Imagens de container, docker-compose com dois nós e release

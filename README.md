# Batalha Naval - Java TCP

## Integrantes

- Anne Sophia Costa Rodrigues
- Gracyelle Mêllissa de Amorim Silva
- Carlos Alberto Barbosa de Paula Neto
- Priscila da Silva Pereira
- Gabryenne Yris Bezerra da Rocha

## O que é

Batalha naval é um jogo para 3 jogadores executado no terminal, usando conexão TCP.  
A partida acontece em turnos e o servidor que guarda toda a lógica.
Os clients são as interfaces: recebem mensagens e respondem quando o servidor solicita entrada.

## Dinâmica do jogo

- Participantes: **3 jogadores simultâneos**
- Cada jogador possui um tabuleiro **5x5**
- Cada jogador recebe **2 navios** com **2 posições**
- Os navios são **posicionados automaticamente**
- Um jogador é eliminado quando perde todos os navios
- Vence quem ficar por último

## Turnos e jogadas

- Ordem fixa de turnos: Jogador 1 -> Jogador 2 -> Jogador 3
- No seu turno, você informa **quem será atacado** e a **coordenada** do tiro:

Formato:

```
ALVO LINHA COLUNA
```

Exemplo:

```
2 1 4
```

Regras de validação:

- `ALVO` deve ser **1, 2 ou 3** (não é permitido escolher você mesmo)
- `LINHA` e `COLUNA` devem estar entre **0 e 4**
- Não é permitido repetir a mesma coordenada contra o mesmo alvo na mesma partida
- Jogadores eliminados não jogam mais e não podem ser escolhidos como alvo

## Como iniciar uma sessão

1. Inicie o servidor
2. Conecte exatamente **3 clients**
3. Quando solicitado, cada jogador digita `PRONTO`
4. Após todos confirmarem, a partida começa automaticamente

## Revanche (jogar novamente)

Ao final de cada partida, todos os jogadores recebem a pergunta:

- `Quer jogar novamente? (sim/nao)`

Condições:

- Só inicia uma nova partida se **todos** responderem `sim`
- Se alguém responder `nao`, a sessão é encerrada para todos os clientes

## Execução

### Servidor

Para executar o servidor, entre na pasta **BatalhaNaval**, depois em **src** e execute:

```bash
javac BatalhaNavalServer.java
java BatalhaNavalServer
```

### Cliente

Para executer o client, entre na pasta "BatalhaNvalClient", depois em **src** e abra **3 terminais** (um por jogador). Execute em cada um deles:

```bash
javac BatalhaNavalClient.java
java BatalhaNavalClient
```

## Configurações padrão

- Host: `localhost`
- Porta: `1111`

Para jogar em máquinas diferentes, altere o host no client:

```java
new Socket("IP_DO_SERVIDOR", 12345)
```

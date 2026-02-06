import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

public class BatalhaNavalServer {
  private static final int PORTA = 1111;
  private static final int NUM_JOGADORES = 3;

  private static final int N = 5;
  private static final int NAVIOS_POR_JOGADOR = 2;
  private static final int TAM_NAVIO = 2;

  private static final String DISCONNECT = "__DISCONNECT__";

  private static final Random RND = new Random();

  private enum Fase { AGUARDANDO_CONEXOES, HANDSHAKE_PRONTO, EM_PARTIDA, REPLAY, ENCERRAR_SESSAO }

  private static final class Ponto {
    final int r, c;
    Ponto(int r, int c) { this.r = r; this.c = c; }
  }

  private static final class Navio {
    final List<Ponto> celulas = new ArrayList<>();
    boolean contem(int r, int c) {
      for (Ponto p : celulas) if (p.r == r && p.c == c) return true;
      return false;
    }
  }

  private static final class Jogador {
    final Socket socket;
    final BufferedReader in;
    final PrintWriter out;

    final int id;      // 0..2
    final String nome;

    volatile boolean conectado = true;
    boolean pronto = false;
    boolean eliminado = false;

    final char[][] board = new char[N][N];
    final List<Navio> navios = new ArrayList<>();

    final char[][][] shots = new char[NUM_JOGADORES][N][N];

    final BlockingQueue<String> fila = new LinkedBlockingQueue<>();

    Jogador(Socket socket, int id) throws IOException {
      this.socket = socket;
      this.id = id;
      this.nome = "Jogador " + (id + 1);

      this.in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
      this.out = new PrintWriter(socket.getOutputStream(), true);

      iniciarLeitor();
      resetarParaNovaPartida();
    }

    void iniciarLeitor() {
      Thread t = new Thread(() -> {
        try {
          String line;
          while ((line = in.readLine()) != null) {
            fila.offer(line.trim());
          }
        } catch (IOException ignored) {
        } finally {
          conectado = false;
          fila.offer(DISCONNECT);
        }
      });
      t.setDaemon(true);
      t.start();
    }

    void enviar(String msg) { out.println(msg); }

    void fechar() {
      try { socket.close(); } catch (IOException ignored) {}
      conectado = false;
    }

    void resetarParaNovaPartida() {
      eliminado = false;
      for (int r = 0; r < N; r++) Arrays.fill(board[r], '.');
      navios.clear();

      for (int t = 0; t < NUM_JOGADORES; t++) {
        for (int r = 0; r < N; r++) Arrays.fill(shots[t][r], '.');
      }
    }
  }

  private static final Jogador[] players = new Jogador[NUM_JOGADORES];
  private static Fase fase = Fase.AGUARDANDO_CONEXOES;

  public static void main(String[] args) throws IOException {
    try (ServerSocket serverSocket = new ServerSocket(PORTA)) {
      System.out.println("Servidor iniciado | PORTA: " + PORTA);

      while (true) {
        try {
          rodarSessao(serverSocket);
        } catch (Exception e) {
          encerrarSessao("Erro na sessão.");
        }
      }
    }
  }

  private static void rodarSessao(ServerSocket serverSocket) throws IOException {
    fase = Fase.AGUARDANDO_CONEXOES;

    while (true) {
      switch (fase) {
        case AGUARDANDO_CONEXOES -> {
          aceitarJogadores(serverSocket);
          fase = Fase.HANDSHAKE_PRONTO;
        }

        case HANDSHAKE_PRONTO -> {
          if (handshakePronto()) {
            fase = Fase.EM_PARTIDA;
          } else {
            encerrarSessao("Um jogador desconectou.");
            return;
          }
        }

        case EM_PARTIDA -> {
          prepararNovaPartida();
          boolean ok = executarPartida();
          if (!ok) {
            encerrarSessao("Um jogador desconectou.");
            return;
          }
          fase = Fase.REPLAY;
        }

        case REPLAY -> {
          boolean continuar = replayUnanime();
          if (continuar) {
            broadcast("Todos confirmaram 'sim'. Reiniciando...\n");
            fase = Fase.EM_PARTIDA;
          } else {
            return;
          }
        }

        case ENCERRAR_SESSAO -> {
          encerrarSessao("Sessão encerrada.");
          return;
        }
      }
    }
  }

  private static void aceitarJogadores(ServerSocket serverSocket) throws IOException {
    for (int i = 0; i < NUM_JOGADORES; i++) players[i] = null;

    for (int i = 0; i < NUM_JOGADORES; i++) {
      Socket s = serverSocket.accept();
      players[i] = new Jogador(s, i);

      players[i].enviar("Você entrou! Você é o " + players[i].nome);
      broadcast("** " + players[i].nome + " entrou no jogo. (" + (i + 1) + "/" + NUM_JOGADORES + ")");
    }

    broadcast("\nTodos os 3 jogadores conectados!");
  }

  private static boolean handshakePronto() {
    broadcast("\n=== INSTRUÇÕES ===");
    broadcast("1. Digite PRONTO para iniciar.");
    broadcast("2. Turnos: Jogador 1 > Jogador 2 > Jogador 3.");
    broadcast("3. No seu turno, ataque um adversário digitando: ALVO LINHA COLUNA");
    broadcast("   Exemplo: 2 1 4  (atira no Jogador 2, linha 1, coluna 4)");
    broadcast("   Valores válidos: alvo=1..3 (exceto você), linha/coluna=0..4");
    broadcast("4. Você não pode atirar duas vezes no mesmo lugar no mesmo alvo.");
    broadcast("=============================================\n");

    for (Jogador j : players) {
      if (j == null || !j.conectado) return false;
      j.enviar("Digite PRONTO para iniciar:");
      j.enviar("INPUT:PRONTO");
    }

    for (Jogador j : players) {
      if (j == null || !j.conectado) return false;
      String resp = esperar(j);
      if (resp == null) return false;

      while (!resp.equalsIgnoreCase("PRONTO")) {
        j.enviar("Você precisa digitar PRONTO:");
        j.enviar("INPUT:PRONTO");
        resp = esperar(j);
        if (resp == null) return false;
      }
      j.pronto = true;
    }

    broadcast("Todos entraram. A partida vai iniciar...\n");
    return true;
  }

  private static void prepararNovaPartida() {
    for (Jogador j : players) j.resetarParaNovaPartida();

    // Gera um layout único e replica para todos
    List<Navio> layout = gerarLayoutNaviosUnico();
    for (Jogador j : players) aplicarLayoutNavios(j, layout);

    broadcast("*** PARTIDA INICIADA ***");
    broadcast("Cada player tem " + NAVIOS_POR_JOGADOR + " navios de tamanho " + TAM_NAVIO + ".");
    broadcast("Objetivo: ser o ÚLTIMO jogador vivo.\n");

    enviarEstadoParaTodos("Estado inicial:");
  }

  //*****NOVOS MÉTODOS*****
  private static List<Navio> gerarLayoutNaviosUnico() {
    char[][] temp = new char[N][N];
    for (int r = 0; r < N; r++) Arrays.fill(temp[r], '.');

    List<Navio> navios = new ArrayList<>();
    int placed = 0;

    while (placed < NAVIOS_POR_JOGADOR) {
      boolean horizontal = RND.nextBoolean();
      int r = RND.nextInt(N);
      int c = RND.nextInt(N);

      List<Ponto> cells = new ArrayList<>();
      for (int k = 0; k < TAM_NAVIO; k++) {
        int rr = r + (horizontal ? 0 : k);
        int cc = c + (horizontal ? k : 0);
        cells.add(new Ponto(rr, cc));
      }

      if (!dentroDoTabuleiro(cells)) continue;
      if (sobrepoe(temp, cells)) continue;

      Navio navio = new Navio();
      for (Ponto p : cells) {
        navio.celulas.add(p);
        temp[p.r][p.c] = 'S';
      }

      navios.add(navio);
      placed++;
    }

    return navios;
  }

  private static void aplicarLayoutNavios(Jogador j, List<Navio> layout) {
    for (int r = 0; r < N; r++) Arrays.fill(j.board[r], '.');
    j.navios.clear();

    for (Navio base : layout) {
      Navio n = new Navio();
      for (Ponto p : base.celulas) {
        Ponto cp = new Ponto(p.r, p.c);
        n.celulas.add(cp);
        j.board[cp.r][cp.c] = 'S';
      }
      j.navios.add(n);
    }
  }

  private static boolean executarPartida() {
    int atual = 0;

    while (true) {
      if (contarVivos() <= 1) {
        int vencedor = acharVencedor();
        if (vencedor != -1) broadcast("\n*** VENCEDOR: Jogador " + (vencedor + 1) + " ***\n");
        else broadcast("\n Partida encerrada!\n");
        return true;
      }

      atual = proximoVivo(atual);
      Jogador jogador = players[atual];
      if (jogador == null || !jogador.conectado) return false;

      broadcast("AGUARDE: " + jogador.nome + " está definindo sua jogada...");

      jogador.fila.clear();

      jogador.enviar("SUA VEZ: digite ALVO LINHA COLUNA (ex: 2 1 4)");
      jogador.enviar("INPUT:TIRO");

      String entrada = esperar(jogador);
      if (entrada == null) return false;

      int[] tiro = parseTiro(entrada);
      if (tiro == null) {
        jogador.enviar("Coordenada inválida Use: ALVO LINHA COLUNA  (ex: 2 1 4)");
        continue;
      }

      int alvoHumano = tiro[0];
      int r = tiro[1];
      int c = tiro[2];

      int alvo = alvoHumano - 1;

      if (alvo < 0 || alvo >= NUM_JOGADORES) {
        jogador.enviar("Alvo inválido! Use 1..3.");
        continue;
      }
      if (alvo == jogador.id) {
        jogador.enviar("Você não pode atirar no seu próprio tabuleiro");
        continue;
      }
      if (players[alvo].eliminado) {
        jogador.enviar("Esse alvo não está mais no jogo. Escolha outro alvo");
        continue;
      }
      if (r < 0 || r >= N || c < 0 || c >= N) {
        jogador.enviar("Coordenadas inválidas! Linha/coluna devem ser 0..4.");
        continue;
      }
      if (jogador.shots[alvo][r][c] != '.') {
        jogador.enviar("Você já atirou nessa coordenada nesse alvo. Tente outra.");
        continue;
      }

      Jogador target = players[alvo];
      String resultado = aplicarTiro(jogador, target, r, c);

      broadcast("\nJogada: " + jogador.nome + " atacou " + target.nome +
          " em (" + r + "," + c + ") -> " + resultado + "\n");

      enviarEstadoParaTodos("Após a jogada de " + jogador.nome + ":");

      atual = (atual + 1) % NUM_JOGADORES;
    }
  }

  private static boolean replayUnanime() {
    broadcast("O jogo terminou! Para continuar jogando todos precisam digitar 'sim'");

    String[] respostas = new String[NUM_JOGADORES];

    for (Jogador j : players) {
      if (j == null || !j.conectado) return encerrarSessaoEFalse("Um jogador desconectou!");
      j.enviar("Quer jogar novamente? (sim/nao)");
      j.enviar("INPUT:REPLAY");
    }

    for (Jogador j : players) {
      String r = esperar(j);
      if (r == null) return encerrarSessaoEFalse("Um jogador desconectou!");
      respostas[j.id] = r.trim().toLowerCase();
    }

    boolean todosSim = true;
    for (String r : respostas) {
      if (!"sim".equals(r)) { todosSim = false; break; }
    }

    if (todosSim) return true;

    encerrarSessao("Alguém respondeu não. Encerrando...");
    return false;
  }

  private static String aplicarTiro(Jogador atacante, Jogador alvo, int r, int c) {
    char cell = alvo.board[r][c];

    if (cell == 'S') {
      alvo.board[r][c] = 'X';
      atacante.shots[alvo.id][r][c] = 'X';

      boolean afundou = navioAfundou(alvo, r, c);
      String texto = afundou
          ? "*** ACERTOU e AFUNDOU um navio do " + alvo.nome + "!"
          : "*** ACERTOU um navio do " + alvo.nome + "!";

      if (todosNaviosAfundados(alvo)) {
        alvo.eliminado = true;
        texto += " ✅ " + alvo.nome + " foi ELIMINADO!";
      }

      return texto;
    }

    if (cell == '.') {
      alvo.board[r][c] = 'O';
      atacante.shots[alvo.id][r][c] = 'O';
      return "ÁGUA no " + alvo.nome + ".";
    }

    atacante.shots[alvo.id][r][c] = 'O';
    return "ÁGUA no " + alvo.nome + ".";
  }
  //****MÉTODO NÃO MAIS UTILIZADO****
  private static void posicionarNaviosAutomatico(Jogador j) {
    int placed = 0;
    while (placed < NAVIOS_POR_JOGADOR) {
      boolean horizontal = RND.nextBoolean();
      int r = RND.nextInt(N);
      int c = RND.nextInt(N);

      List<Ponto> cells = new ArrayList<>();
      for (int k = 0; k < TAM_NAVIO; k++) {
        int rr = r + (horizontal ? 0 : k);
        int cc = c + (horizontal ? k : 0);
        cells.add(new Ponto(rr, cc));
      }

      if (!dentroDoTabuleiro(cells)) continue;
      if (sobrepoe(j.board, cells)) continue;

      Navio navio = new Navio();
      for (Ponto p : cells) {
        navio.celulas.add(p);
        j.board[p.r][p.c] = 'S';
      }

      j.navios.add(navio);
      placed++;
    }
  }

  private static boolean dentroDoTabuleiro(List<Ponto> cells) {
    for (Ponto p : cells) {
      if (p.r < 0 || p.r >= N || p.c < 0 || p.c >= N) return false;
    }
    return true;
  }

  private static boolean sobrepoe(char[][] board, List<Ponto> cells) {
    for (Ponto p : cells) {
      if (board[p.r][p.c] != '.') return true;
    }
    return false;
  }

  private static boolean navioAfundou(Jogador alvo, int hitR, int hitC) {
    for (Navio n : alvo.navios) {
      if (!n.contem(hitR, hitC)) continue;

      for (Ponto p : n.celulas) {
        if (alvo.board[p.r][p.c] != 'X') return false;
      }
      return true;
    }
    return false;
  }

  private static boolean todosNaviosAfundados(Jogador alvo) {
    for (Navio n : alvo.navios) {
      for (Ponto p : n.celulas) {
        if (alvo.board[p.r][p.c] != 'X') return false;
      }
    }
    return true;
  }

  private static int naviosRestantes(Jogador j) {
    int count = 0;
    for (Navio n : j.navios) {
      boolean afundou = true;
      for (Ponto p : n.celulas) {
        if (j.board[p.r][p.c] != 'X') { afundou = false; break; }
      }
      if (!afundou) count++;
    }
    return count;
  }

  private static void enviarEstadoParaTodos(String titulo) {
    for (Jogador viewer : players) {
      if (viewer != null && viewer.conectado) {
        enviarEstadoPara(viewer, titulo);
      }
    }
  }

  private static void enviarEstadoPara(Jogador viewer, String titulo) {
    StringBuilder sb = new StringBuilder();
    sb.append("\nSTATE: ").append(titulo).append("\n");

    for (Jogador p : players) {
      sb.append(p.nome)
          .append(" - ")
          .append(p.eliminado ? "ELIMINADO" : "VIVO")
          .append(" | Navios restantes: ")
          .append(naviosRestantes(p))
          .append("\n");
    }

    sb.append("\nSEU TABULEIRO (S=navio, X=acerto sofrido, O=tiro na água sofrido)\n");
    sb.append(renderBoard(viewer.board));

    for (Jogador p : players) {
      if (p.id == viewer.id) continue;
      sb.append("\nSEUS TIROS NO ").append(p.nome).append(" (X=acerto, O=água)\n");
      sb.append(renderShots(viewer.shots[p.id]));
    }

    viewer.enviar(sb.toString());
  }

  private static String renderBoard(char[][] b) {
    StringBuilder sb = new StringBuilder();
    sb.append("     0 1 2 3 4\n");
    for (int r = 0; r < N; r++) {
      sb.append(" ").append(r).append(" | ");
      for (int c = 0; c < N; c++) {
        sb.append(b[r][c]);
        if (c < N - 1) sb.append(" ");
      }
      sb.append("\n");
    }
    return sb.toString();
  }

  private static String renderShots(char[][] s) {
    StringBuilder sb = new StringBuilder();
    sb.append("     0 1 2 3 4\n");
    for (int r = 0; r < N; r++) {
      sb.append(" ").append(r).append(" | ");
      for (int c = 0; c < N; c++) {
        sb.append(s[r][c]);
        if (c < N - 1) sb.append(" ");
      }
      sb.append("\n");
    }
    return sb.toString();
  }

  private static int contarVivos() {
    int vivos = 0;
    for (Jogador j : players) if (!j.eliminado) vivos++;
    return vivos;
  }

  private static int acharVencedor() {
    int id = -1;
    for (Jogador j : players) {
      if (!j.eliminado) id = j.id;
    }
    return id;
  }

  private static int proximoVivo(int start) {
    int cur = start;
    for (int k = 0; k < NUM_JOGADORES; k++) {
      if (!players[cur].eliminado) return cur;
      cur = (cur + 1) % NUM_JOGADORES;
    }
    return start;
  }

  private static void broadcast(String msg) {
    for (Jogador j : players) {
      if (j != null && j.conectado) j.enviar(msg);
    }
  }

  private static String esperar(Jogador j) {
    try {
      String msg = j.fila.take();
      if (DISCONNECT.equals(msg)) return null;
      return msg;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    }
  }

  private static int[] parseTiro(String entrada) {
    try {
      String[] p = entrada.trim().split("\\s+");
      if (p.length != 3) return null;
      int alvo = Integer.parseInt(p[0]);
      int r = Integer.parseInt(p[1]);
      int c = Integer.parseInt(p[2]);
      return new int[]{alvo, r, c};
    } catch (Exception e) {
      return null;
    }
  }

  private static void encerrarSessao(String motivo) {
    broadcast("\n**** JOGO FINALIZADO ****");
    broadcast(motivo);

    for (int i = 0; i < NUM_JOGADORES; i++) {
      Jogador j = players[i];
      if (j != null) {
        try { j.enviar("Conexão encerrada..."); } catch (Exception ignored) {}
        j.fechar();
        players[i] = null;
      }
    }
  }

  private static boolean encerrarSessaoEFalse(String motivo) {
    encerrarSessao(motivo);
    return false;
  }
}

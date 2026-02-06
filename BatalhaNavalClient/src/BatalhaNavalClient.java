import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;

public class BatalhaNavalClient {
  public static void main(String[] args) throws IOException {
    Socket socket = new Socket("localhost", 1111);

    BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
    BufferedReader teclado = new BufferedReader(new InputStreamReader(System.in));
    PrintWriter out = new PrintWriter(socket.getOutputStream(), true);

    String msg;
    while ((msg = in.readLine()) != null) {
      if (msg.startsWith("INPUT:")) {
        String input = teclado.readLine();
        out.println(input);
        continue;
      }

      System.out.println(msg);
    }

    socket.close();
    System.out.println("Conexão encerrada...");
  }
}

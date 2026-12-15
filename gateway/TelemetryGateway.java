package gateway;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class TelemetryGateway {
    private static final int PORT = 9090;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static final AtomicInteger validPackets = new AtomicInteger(0);
    private static final AtomicInteger droppedPackets = new AtomicInteger(0);

    public static void main(String[] args) {
        ExecutorService clientPool = Executors.newCachedThreadPool();

        System.out.println("====================================================");
        System.out.println(" PulseMesh Multi-Threaded Gateway (Port " + PORT + ")");
        System.out.println(" Checksum Validation: ENABLED");
        System.out.println("====================================================");

        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            while (true) {
                Socket clientSocket = serverSocket.accept();
                clientPool.submit(() -> handleClient(clientSocket));
            }
        } catch (IOException e) {
            System.err.println("[ERROR] Gateway failed on port " + PORT + ": " + e.getMessage());
        } finally {
            clientPool.shutdown();
        }
    }

    private static void handleClient(Socket clientSocket) {
        String clientAddr = clientSocket.getInetAddress().getHostAddress() + ":" + clientSocket.getPort();
        System.out.println("[CONNECTED] Client session started -> " + clientAddr);

        try (
            clientSocket;
            BufferedReader in = new BufferedReader(new InputStreamReader(clientSocket.getInputStream()));
            PrintWriter out = new PrintWriter(clientSocket.getOutputStream(), true)
        ) {
            String packet;
            int sessionSeq = 0;

            while ((packet = in.readLine()) != null) {
                sessionSeq++;
                String now = LocalTime.now().format(TIME_FMT);

                if (PacketCodec.isValid(packet)) {
                    int totalValid = validPackets.incrementAndGet();
                    System.out.printf("[%s] [VALID #%d]   %s%n", now, totalValid, packet);
                    out.println("ACK|" + sessionSeq + "|OK");
                } else {
                    int totalDropped = droppedPackets.incrementAndGet();
                    System.out.printf("[%s] [DROPPED #%d] Corrupted checksum -> %s%n", now, totalDropped, packet);
                    out.println("NACK|" + sessionSeq + "|CHECKSUM_ERROR");
                }
            }
        } catch (IOException e) {
            System.out.println("[WARN] Session interrupted (" + clientAddr + "): " + e.getMessage());
        }

        System.out.println("[DISCONNECTED] Client session ended -> " + clientAddr);
    }
}
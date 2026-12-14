package gateway;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public class TelemetryGateway {
    private static final int PORT = 9090;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    public static void main(String[] args) {
        System.out.println("==========================================");
        System.out.println(" PulseMesh Gateway listening on port " + PORT);
        System.out.println(" Waiting for virtual IoT nodes...");
        System.out.println("==========================================");

        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            while (true) {
                try (
                    Socket clientSocket = serverSocket.accept();
                    BufferedReader in = new BufferedReader(new InputStreamReader(clientSocket.getInputStream()));
                    PrintWriter out = new PrintWriter(clientSocket.getOutputStream(), true)
                ) {
                    System.out.println("[CONNECTED] Node connected from " + clientSocket.getInetAddress().getHostAddress());

                    String packet;
                    int packetCount = 0;

                    while ((packet = in.readLine()) != null) {
                        packetCount++;
                        String now = LocalTime.now().format(TIME_FMT);
                        System.out.printf("[%s] RX #%d -> %s%n", now, packetCount, packet);

                        // Send acknowledgment back so simulator can measure Round-Trip Time (RTT)
                        out.println("ACK|" + packetCount);
                    }

                    System.out.println("[DISCONNECTED] Virtual node closed connection.\n");
                } catch (IOException e) {
                    System.out.println("[WARN] Connection interrupted: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            System.err.println("[ERROR] Could not bind to port " + PORT + ": " + e.getMessage());
        }
    }
}
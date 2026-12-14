package simulator;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.time.Instant;
import java.util.Random;

public class SensorSimulator {
    private static final String HOST = "127.0.0.1";
    private static final int PORT = 9090;

    public static void main(String[] args) {
        String[] nodes = {"NODE-TEMP-01", "NODE-AQI-02", "NODE-ROUTER-03"};
        String[] metrics = {"TEMP", "AQI", "CPU_LOAD"};
        Random random = new Random();

        System.out.println("[PulseMesh Simulator] Connecting to gateway at " + HOST + ":" + PORT + "...");

        try (
            Socket socket = new Socket(HOST, PORT);
            PrintWriter out = new PrintWriter(socket.getOutputStream(), true);
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()))
        ) {
            System.out.println("[CONNECTED] Streaming virtual telemetry (Press Ctrl+C to stop)\n");

            int sequence = 1;
            while (true) {
                int idx = sequence % nodes.length;
                String nodeId = nodes[idx];
                String metric = metrics[idx];
                String value = generateReading(metric, random);
                long timestamp = Instant.now().getEpochSecond();

                // Packet format: NODE_ID|TIMESTAMP|METRIC|VALUE
                String packet = String.format("%s|%d|%s|%s", nodeId, timestamp, metric, value);

                long startNano = System.nanoTime();
                out.println(packet);
                String reply = in.readLine();
                double rttMs = (System.nanoTime() - startNano) / 1_000_000.0;

                if (reply == null) {
                    System.out.println("[ERROR] Gateway closed the connection.");
                    break;
                }

                System.out.printf("[TX #%d] %-42s | Reply: %-8s | RTT: %.2f ms%n",
                        sequence, packet, reply, rttMs);

                sequence++;
                Thread.sleep(2000);
            }
        } catch (IOException e) {
            System.err.println("[ERROR] Gateway unreachable. Start TelemetryGateway first! (" + e.getMessage() + ")");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.out.println("\n[STOPPED] Simulator shut down cleanly.");
        }
    }

    private static String generateReading(String metric, Random random) {
        return switch (metric) {
            case "TEMP" -> String.format("%.1fC", 22.0 + random.nextDouble() * 8.0);
            case "AQI" -> String.valueOf(35 + random.nextInt(55));
            case "CPU_LOAD" -> String.format("%.1f%%", 15.0 + random.nextDouble() * 60.0);
            default -> "0";
        };
    }
}
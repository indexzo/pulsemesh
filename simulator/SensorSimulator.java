package simulator;

import gateway.PacketCodec;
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
        String fleetPrefix = (args.length > 0) ? args[0] : "FLEET-A";
        String[] nodes = {fleetPrefix + "-TEMP-01", fleetPrefix + "-AQI-02", fleetPrefix + "-ROUTER-03"};
        String[] metrics = {"TEMP", "AQI", "CPU_LOAD"};
        Random random = new Random();

        System.out.println("[" + fleetPrefix + "] Connecting to PulseMesh Gateway at " + HOST + ":" + PORT + "...");

        try (
            Socket socket = new Socket(HOST, PORT);
            PrintWriter out = new PrintWriter(socket.getOutputStream(), true);
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()))
        ) {
            System.out.println("[CONNECTED] Streaming signed telemetry (Press Ctrl+C to stop)\n");

            int sequence = 1;
            while (true) {
                int idx = sequence % nodes.length;
                String nodeId = nodes[idx];
                String metric = metrics[idx];
                String value = generateReading(metric, random);
                long timestamp = Instant.now().getEpochSecond();

                String packet = PacketCodec.encode(nodeId, timestamp, metric, value);

                // Simulate network noise on every 4th packet to test checksum rejection
                boolean simulatedNoise = (sequence % 4 == 0);
                if (simulatedNoise) {
                    packet = corruptPacket(packet);
                }

                long startNano = System.nanoTime();
                out.println(packet);
                String reply = in.readLine();
                double rttMs = (System.nanoTime() - startNano) / 1_000_000.0;

                if (reply == null) {
                    System.out.println("[ERROR] Gateway closed the connection.");
                    break;
                }

                String tag = simulatedNoise ? "NOISE" : "CLEAN";
                System.out.printf("[TX #%d | %-5s] %-48s | %-21s | RTT: %.2f ms%n",
                        sequence, tag, packet, reply, rttMs);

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

    private static String corruptPacket(String packet) {
        char[] chars = packet.toCharArray();
        int targetIdx = Math.min(15, chars.length - 6);
        chars[targetIdx] = (chars[targetIdx] == '9') ? '0' : '9';
        return new String(chars);
    }
}
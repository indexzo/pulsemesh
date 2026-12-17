package gateway;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Deque;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class TelemetryGateway {
    private static final int TCP_PORT = 9090;
    private static final int HTTP_PORT = 8080;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final long START_EPOCH = Instant.now().getEpochSecond();

    private static final AtomicInteger validPackets = new AtomicInteger(0);
    private static final AtomicInteger droppedPackets = new AtomicInteger(0);
    private static final AtomicBoolean chaosMode = new AtomicBoolean(false);
    private static final Random chaosRandom = new Random();

    private static final Deque<String> recentEvents = new ConcurrentLinkedDeque<>();
    private static final Map<String, String> nodeStates = new ConcurrentHashMap<>();

    public static void main(String[] args) {
        ExecutorService clientPool = Executors.newCachedThreadPool();

        try {
            startHttpServer();
        } catch (IOException e) {
            System.err.println("[WARN] HTTP Dashboard server failed on port " + HTTP_PORT + ": " + e.getMessage());
        }

        System.out.println("==========================================================");
        System.out.println(" PulseMesh Multi-Threaded Gateway (TCP Port " + TCP_PORT + ")");
        System.out.println(" Live Control Dashboard URL: http://localhost:" + HTTP_PORT);
        System.out.println("==========================================================");

        try (ServerSocket serverSocket = new ServerSocket(TCP_PORT)) {
            while (true) {
                Socket clientSocket = serverSocket.accept();
                clientPool.submit(() -> handleClient(clientSocket));
            }
        } catch (IOException e) {
            System.err.println("[ERROR] Gateway failed on port " + TCP_PORT + ": " + e.getMessage());
        } finally {
            clientPool.shutdown();
        }
    }

    private static void startHttpServer() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(HTTP_PORT), 0);

        server.createContext("/api/metrics", exchange -> {
            addCorsHeaders(exchange);
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            sendJson(exchange, 200, buildMetricsJson());
        });

        server.createContext("/api/chaos", exchange -> {
            addCorsHeaders(exchange);
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            boolean nextState = !chaosMode.get();
            chaosMode.set(nextState);
            System.out.println("[CHAOS MODE] Toggled -> " + (nextState ? "ENABLED" : "DISABLED"));
            sendJson(exchange, 200, "{\"chaosMode\":" + nextState + "}");
        });

        server.createContext("/", TelemetryGateway::serveStaticFile);
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();
    }

    private static void serveStaticFile(HttpExchange exchange) throws IOException {
        String reqPath = exchange.getRequestURI().getPath();
        String fileName = switch (reqPath) {
            case "/", "/index.html" -> "index.html";
            case "/style.css" -> "style.css";
            case "/app.js" -> "app.js";
            default -> null;
        };

        if (fileName == null) {
            exchange.sendResponseHeaders(404, -1);
            return;
        }

        Path filePath = Path.of("dashboard", fileName);
        if (!Files.exists(filePath)) {
            byte[] msg = ("Missing file: " + filePath).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(404, msg.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(msg);
            }
            return;
        }

        String contentType = switch (fileName) {
            case "index.html" -> "text/html; charset=utf-8";
            case "style.css" -> "text/css; charset=utf-8";
            case "app.js" -> "application/javascript; charset=utf-8";
            default -> "application/octet-stream";
        };

        byte[] content = Files.readAllBytes(filePath);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(200, content.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(content);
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
                boolean checksumOk = PacketCodec.isValid(packet);
                boolean chaosDrop = chaosMode.get() && (chaosRandom.nextInt(100) < 45);

                if (checksumOk && !chaosDrop) {
                    int totalValid = validPackets.incrementAndGet();
                    System.out.printf("[%s] [VALID #%d]   %s%n", now, totalValid, packet);
                    recordTelemetry(now, packet, "VALID");
                    out.println("ACK|" + sessionSeq + "|OK");
                } else {
                    int totalDropped = droppedPackets.incrementAndGet();
                    String reason = !checksumOk ? "CHECKSUM_ERROR" : "CHAOS_DROP";
                    System.out.printf("[%s] [DROPPED #%d] (%s) -> %s%n", now, totalDropped, reason, packet);
                    recordTelemetry(now, packet, "DROPPED");
                    out.println("NACK|" + sessionSeq + "|" + reason);
                }
            }
        } catch (IOException e) {
            System.out.println("[WARN] Session interrupted (" + clientAddr + "): " + e.getMessage());
        }

        System.out.println("[DISCONNECTED] Client session ended -> " + clientAddr);
    }

    private static void recordTelemetry(String time, String rawPacket, String status) {
        String[] parts = rawPacket.split("\\|");
        String nodeId = (parts.length >= 4) ? cleanJson(parts[0]) : "UNKNOWN-NODE";
        String metric = (parts.length >= 4) ? cleanJson(parts[2]) : "RAW";
        String value = (parts.length >= 4) ? cleanJson(parts[3]) : "-";
        String safeRaw = cleanJson(rawPacket);

        if ("VALID".equals(status)) {
            String nodeJson = String.format(
                "{\"nodeId\":\"%s\",\"metric\":\"%s\",\"value\":\"%s\",\"updatedAt\":\"%s\"}",
                nodeId, metric, value, time
            );
            nodeStates.put(nodeId, nodeJson);
        }

        String eventJson = String.format(
            "{\"time\":\"%s\",\"nodeId\":\"%s\",\"metric\":\"%s\",\"value\":\"%s\",\"status\":\"%s\",\"raw\":\"%s\"}",
            time, nodeId, metric, value, status, safeRaw
        );

        synchronized (recentEvents) {
            recentEvents.addFirst(eventJson);
            while (recentEvents.size() > 15) {
                recentEvents.removeLast();
            }
        }
    }

    private static String buildMetricsJson() {
        long uptime = Math.max(1, Instant.now().getEpochSecond() - START_EPOCH);
        String nodesJson = "[" + String.join(",", nodeStates.values()) + "]";
        String eventsJson;
        synchronized (recentEvents) {
            eventsJson = "[" + String.join(",", recentEvents) + "]";
        }

        return String.format(
            "{\"uptimeSec\":%d,\"validPackets\":%d,\"droppedPackets\":%d,\"chaosMode\":%b,\"nodes\":%s,\"events\":%s}",
            uptime, validPackets.get(), droppedPackets.get(), chaosMode.get(), nodesJson, eventsJson
        );
    }

    private static String cleanJson(String input) {
        return input.replace("\\", "").replace("\"", "");
    }

    private static void addCorsHeaders(HttpExchange exchange) {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
    }

    private static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
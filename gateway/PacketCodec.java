package gateway;

public class PacketCodec {

    // Positional checksum: detects both modified values and swapped characters
    public static int computeChecksum(String payload) {
        int sum = 0;
        for (int i = 0; i < payload.length(); i++) {
            sum = (sum + (payload.charAt(i) * (i + 1))) % 10000;
        }
        return sum;
    }

    // Format: NODE_ID|TIMESTAMP|METRIC|VALUE|CHECKSUM
    public static String encode(String nodeId, long timestamp, String metric, String value) {
        String payload = String.format("%s|%d|%s|%s", nodeId, timestamp, metric, value);
        int checksum = computeChecksum(payload);
        return String.format("%s|%04d", payload, checksum);
    }

    public static boolean isValid(String rawPacket) {
        if (rawPacket == null || rawPacket.isBlank()) {
            return false;
        }

        String[] parts = rawPacket.split("\\|");
        if (parts.length != 5) {
            return false;
        }

        String payload = String.join("|", parts[0], parts[1], parts[2], parts[3]);
        int expectedChecksum = computeChecksum(payload);

        try {
            int receivedChecksum = Integer.parseInt(parts[4].trim());
            return expectedChecksum == receivedChecksum;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
package tests;

import gateway.PacketCodec;

public class PacketValidatorTest {
    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        System.out.println("Running PulseMesh PacketValidatorTest...");

        testValidPacketPasses();
        testTamperedPayloadFails();
        testTamperedChecksumFails();
        testMalformedPacketFails();

        System.out.printf("%nTest Summary: %d passed, %d failed%n", passed, failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void testValidPacketPasses() {
        String packet = PacketCodec.encode("NODE-TEMP-01", 1734185000L, "TEMP", "24.8C");
        assertCondition(PacketCodec.isValid(packet), "Valid encoded packet should pass checksum validation");
    }

    private static void testTamperedPayloadFails() {
        String packet = PacketCodec.encode("NODE-TEMP-01", 1734185000L, "TEMP", "24.8C");
        String tampered = packet.replace("24.8C", "99.9C");
        assertCondition(!PacketCodec.isValid(tampered), "Packet with modified sensor reading should fail validation");
    }

    private static void testTamperedChecksumFails() {
        String packet = PacketCodec.encode("NODE-AQI-02", 1734185005L, "AQI", "42");
        String wrongChecksum = packet.substring(0, packet.lastIndexOf('|') + 1) + "0000";
        assertCondition(!PacketCodec.isValid(wrongChecksum), "Packet with mismatched checksum should fail validation");
    }

    private static void testMalformedPacketFails() {
        assertCondition(!PacketCodec.isValid("INCOMPLETE|PACKET|ONLY"), "Truncated packet with missing fields should fail");
        assertCondition(!PacketCodec.isValid(""), "Empty packet should fail");
    }

    private static void assertCondition(boolean condition, String description) {
        if (condition) {
            passed++;
            System.out.println("  [PASS] " + description);
        } else {
            failed++;
            System.err.println("  [FAIL] " + description);
        }
    }
}
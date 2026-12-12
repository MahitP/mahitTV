package io.freemytv;

/** Kasa lights: telling an address from an older Wi-Fi apart from one that just didn't answer. */
public final class KasaTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        check(KasaClient.ipv4("192.168.12.164")[3] == (byte) 164, "parses an address");
        check(KasaClient.ipv4("kasa-lamp.local") == null, "a name isn't an address");
        check(KasaClient.ipv4("192.168.1.256") == null, "over 255");
        check(KasaClient.ipv4("192.168.1") == null, "three parts");
        check(KasaClient.ipv4("1.2.3.-4") == null, "a sign");
        byte[] tv = KasaClient.ipv4("192.168.1.160");
        check(KasaClient.sameNetwork(KasaClient.ipv4("192.168.1.22"), tv, 24), "same /24");
        check(!KasaClient.sameNetwork(KasaClient.ipv4("192.168.12.164"), tv, 24), "the old network");
        check(KasaClient.sameNetwork(KasaClient.ipv4("192.168.12.164"), tv, 16), "same /16");
        check(KasaClient.sameNetwork(KasaClient.ipv4("10.9.0.1"), tv, 0), "a /0 holds everything");
        check(KasaClient.onThisNetwork("kasa-lamp.local"), "a name: can't tell, so not blamed");
        System.out.println("KasaTest: " + checks + " checks passed");
    }
}

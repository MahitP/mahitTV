package dev.mahit.tv;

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
        byte[] tv = KasaClient.ipv4("192.168.1.50");
        check(KasaClient.sameNetwork(KasaClient.ipv4("192.168.1.22"), tv, 24), "same /24");
        check(!KasaClient.sameNetwork(KasaClient.ipv4("192.168.12.164"), tv, 24), "the old network");
        check(KasaClient.sameNetwork(KasaClient.ipv4("192.168.12.164"), tv, 16), "same /16");
        check(KasaClient.sameNetwork(KasaClient.ipv4("10.9.0.1"), tv, 0), "a /0 holds everything");
        check(KasaClient.onThisNetwork("kasa-lamp.local"), "a name: can't tell, so not blamed");
        // MACs: plugs say "mac" with colons, bulbs "mic_mac" without
        check(KasaClient.mac("00:11:22:33:44:55").equals("001122334455"), "a plug's MAC");
        check(KasaClient.mac("50C7BF0A1B2C").equals("50C7BF0A1B2C"), "a bulb's MAC");
        check(KasaClient.mac("3c:78:95").isEmpty() && KasaClient.mac(null).isEmpty(), "not a MAC");
        // where a light was last found: only for the address config.properties still names
        String[] l = KasaClient.learned("192.168.1.60|001122334455|192.168.1.42", "192.168.1.60");
        check(l != null && l[0].equals("001122334455") && l[1].equals("192.168.1.42"), "moved, and kept");
        check(KasaClient.learned("192.168.1.60|001122334455|192.168.1.42", "192.168.1.200") == null, "config changed: forgotten");
        check(KasaClient.learned("192.168.1.60||192.168.1.42", "192.168.1.60") == null, "no MAC");
        check(KasaClient.learned("junk", "192.168.1.60") == null && KasaClient.learned(null, "x") == null, "nothing kept");
        System.out.println("KasaTest: " + checks + " checks passed");
    }
}

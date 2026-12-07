package io.freemytv;

import java.net.InetAddress;

/** Phone Remote: which paths answer (only with the secret), what reaches `input text`, and which phones are answered. */
public final class PhoneRemoteTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        String s = "0123456789abcdef0123456789abcdef";
        check("".equals(PhoneRemote.route("/" + s, s)), "the page");
        check("".equals(PhoneRemote.route("/" + s + "/", s)), "the page, slash");
        check("".equals(PhoneRemote.route("/" + s + "?x=1", s)), "the page, query");
        check("up".equals(PhoneRemote.route("/" + s + "/up", s)), "a key");
        check("text".equals(PhoneRemote.route("/" + s + "/text", s)), "text");
        check(PhoneRemote.route("/", s) == null, "no secret");
        check(PhoneRemote.route("/" + s.substring(1), s) == null, "short secret");
        check(PhoneRemote.route("/" + s + "x/up", s) == null, "longer secret");
        check(PhoneRemote.route("/ffffffffffffffffffffffffffffffff/up", s) == null, "old secret");
        check(PhoneRemote.route("/" + s + "/../up", s) == null, "dots");
        check(PhoneRemote.route("/" + s + "/up/down", s) == null, "deeper");
        check(PhoneRemote.route("/" + s + "/UP", s) == null, "only lower-case names");

        check(PhoneRemote.inputText("hello world").equals("hello%sworld"), "space as %s");
        check(PhoneRemote.inputText("it's 100%").equals("its%s100"), "no quote, no percent");
        check(PhoneRemote.inputText("a'; reboot; echo '").equals("a;%sreboot;%secho%s"), "can't leave the quotes");
        check(PhoneRemote.inputText("café\n\tok").equals("cafok"), "printable ASCII only");
        check(PhoneRemote.inputText("$(id)`id`\\").equals("$(id)`id`\\"), "literal inside single quotes");
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 500; i++) longText.append('x');
        check(PhoneRemote.inputText(longText.toString()).length() == 200, "capped");

        check(PhoneRemote.privateAddress(InetAddress.getByName("192.168.1.20")), "192.168/16");
        check(PhoneRemote.privateAddress(InetAddress.getByName("10.0.0.5")), "10/8");
        check(PhoneRemote.privateAddress(InetAddress.getByName("172.20.0.5")), "172.16/12");
        check(!PhoneRemote.privateAddress(InetAddress.getByName("8.8.8.8")), "public");
        check(!PhoneRemote.privateAddress(InetAddress.getByName("127.0.0.1")), "loopback");
        check(!PhoneRemote.privateAddress(InetAddress.getByName("fe80::1")), "IPv6");
        System.out.println("PhoneRemoteTest: " + checks + " checks passed");
    }
}

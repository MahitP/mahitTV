package dev.mahit.tv;

import java.net.InetAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Phone Remote: which paths answer (only with the secret), what reaches `input text`, which phones are answered, and
 * that the mirror's screen is captured once at a time.
 */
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

        // The tool server (tools/tv_mcp.py): the same secret, only its two shapes.
        check("tools".equals(ToolServer.route("/" + s + "/tools", s)), "the tool list");
        check(("tool/launch_app").equals(ToolServer.route("/" + s + "/tool/launch_app?x=1", s)), "a tool");
        check(ToolServer.route("/" + s, s) == null && ToolServer.route("/" + s + "/", s) == null, "no page there");
        check(ToolServer.route("/ffffffffffffffffffffffffffffffff/tools", s) == null, "old secret");
        check(ToolServer.route("/" + s + "/tool/../tools", s) == null, "dots");
        check(ToolServer.route("/" + s + "/tool/Launch", s) == null, "only lower-case names");
        check(ToolServer.route("/" + s + "/tool/a/b", s) == null, "deeper");
        check("ask".equals(ToolServer.route("/" + s + "/ask", s)) && ToolServer.route("/" + s + "/ask/x", s) == null, "Ask Welly");
        check("tools".equals(ToolServer.route("/tools", "")) && "tool/volume".equals(ToolServer.route("/tool/volume", "")), "Bearer paths");
        check(ToolServer.route("/" + s + "/tools", "") == null, "Bearer paths have no secret in them");
        check(ToolServer.bearer("GET /tools HTTP/1.1\r\nAuthorization: Bearer " + s, s), "the Bearer header");
        check(ToolServer.bearer("GET /tools HTTP/1.1\r\nauthorization: bearer " + s, s), "any case");
        check(!ToolServer.bearer("GET /tools HTTP/1.1\r\nAuthorization: Bearer " + s.substring(1), s), "a wrong secret");
        check(!ToolServer.bearer("GET /tools HTTP/1.1\r\nAuthorization: Basic " + s, s), "only Bearer");
        check(!ToolServer.bearer("GET /tools HTTP/1.1", s) && !ToolServer.bearer("GET /tools HTTP/1.1\r\nAuthorization: Bearer ", ""), "none");
        // CORS only for a page on this same address (Phone Remote's own port), never another host.
        check("http://192.168.1.160:7070".equals(ToolServer.sameTv("POST /x HTTP/1.1\r\nHost: 192.168.1.160:7080\r\nOrigin: http://192.168.1.160:7070")),
                "the TV's own page");
        check(ToolServer.sameTv("POST /x HTTP/1.1\r\nHost: 192.168.1.160:7080\r\nOrigin: http://192.168.1.16:7070") == null, "another address");
        check(ToolServer.sameTv("POST /x HTTP/1.1\r\nHost: 192.168.1.160:7080\r\nOrigin: http://192.168.1.160.evil.com:7070") == null, "a lookalike");
        check(ToolServer.sameTv("POST /x HTTP/1.1\r\nHost: 192.168.1.160:7080\r\nOrigin: https://192.168.1.160:7070") == null, "only plain http");
        check(ToolServer.sameTv("POST /x HTTP/1.1\r\nHost: 192.168.1.160:7080") == null, "no Origin: nothing to allow");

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
        check("screen".equals(PhoneRemote.route("/" + s + "/screen", s)), "the mirror's screen");
        screen();
        System.out.println("PhoneRemoteTest: " + checks + " checks passed");
    }

    /** The single-capture guard: no second capture while one runs; the waiting request gets the last frame. */
    private static void screen() throws Exception {
        byte[] first = {1}, second = {2};
        check(PhoneRemote.frame(() -> first) == first, "a capture's frame");
        check(PhoneRemote.frame(() -> null) == null, "a failed capture says so");

        CountDownLatch started = new CountDownLatch(1), finish = new CountDownLatch(1);
        AtomicInteger running = new AtomicInteger(), most = new AtomicInteger();
        Thread slow = new Thread(() -> PhoneRemote.frame(() -> {
            most.set(Math.max(most.get(), running.incrementAndGet()));
            started.countDown();
            finish.await();
            running.decrementAndGet();
            return second;
        }));
        slow.start();
        started.await();
        AtomicInteger calls = new AtomicInteger();
        byte[] during = PhoneRemote.frame(() -> { calls.incrementAndGet(); return new byte[]{3}; });
        check(during == first, "during a capture: the last frame");
        check(calls.get() == 0, "during a capture: no second one");
        finish.countDown();
        slow.join();
        check(most.get() == 1, "one capture at a time");
        check(PhoneRemote.frame(() -> null) == null && PhoneRemote.frame(() -> second) == second, "next capture runs");
    }
}

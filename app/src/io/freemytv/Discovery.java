package io.freemytv;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;

/**
 * How a computer finds this TV for Claude (tools/tv_mcp.py pair): a UDP broadcast "mahittv?" on port 7081 gets back
 * {"tv","name","port"}, only while Allow Claude is on and only to private addresses. The TV's id is a random one
 * (ClaudeLink.tvId), so a paired computer finds it again when its address changes; nothing secret goes out.
 */
final class Discovery {
    static final int PORT = 7081;
    static final String ASK = "mahittv?";
    private static DatagramSocket socket;

    private Discovery() {}

    /** Answers while Allow Claude is on and ToolServer listens on `port`; stops otherwise. */
    static synchronized void follow(ClaudeLink link, int port, String name) {
        boolean want = link.allowed() && port > 0;
        if (!want) {
            if (socket != null) socket.close();
            socket = null;
            return;
        }
        if (socket != null) return;
        try {
            socket = new DatagramSocket(PORT);
        } catch (SocketException e) {
            AppLog.w("Connect Claude: discovery port busy");
            return;
        }
        final DatagramSocket s = socket;
        final byte[] answer = answer(link.tvId(), name, port).getBytes(StandardCharsets.UTF_8);
        Thread t = new Thread(() -> {
            byte[] buf = new byte[64];
            while (!s.isClosed()) {
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    s.receive(p);
                    String asked = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8).trim();
                    if (!ASK.equals(asked) || !PhoneRemote.privateAddress(p.getAddress())) continue;
                    s.send(new DatagramPacket(answer, answer.length, p.getAddress(), p.getPort()));
                } catch (IOException | RuntimeException e) {
                    if (s.isClosed()) break;   // nothing may escape: :home's watchdog counts crashes
                }
            }
        }, "Discovery");
        t.setDaemon(true);
        t.start();
    }

    /** The answer's JSON. Pure, for tests. */
    static String answer(String tv, String name, int port) {
        try {
            return new org.json.JSONObject().put("tv", tv).put("name", name).put("port", port).toString();
        } catch (org.json.JSONException e) {
            return "{}";
        }
    }
}

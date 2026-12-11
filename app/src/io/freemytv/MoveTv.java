package io.freemytv;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Move to another TV (couch-tv #10): pause here, carry on there. The other mahitTVs are the Secret `move_to`, sent with
 * tools/send_key.py: "Bedroom=http://192.168.1.51:7070/<secret>; Kitchen=…", each one's Phone Remote address (a key:
 * it runs that TV). Welly's move_to_tv sends what plays to that TV's ToolServer (port 7080, or the next ones it takes)
 * as its play_here tool. Plain HTTP over a socket (network_security_config only lists the build's own servers), and only
 * to a private IPv4 address written as numbers: nothing is looked up, nothing leaves the home network.
 */
final class MoveTv {
    private MoveTv() {}

    static final String SECRET = Secrets.MOVE_TO;
    private static final int FIRST_PORT = ToolServer.PORT, PORTS = 10, MAX_ANSWER = 16 * 1024;

    /** One TV of `move_to`. */
    static final class Target {
        final String name, host, secret;

        Target(String name, String host, String secret) {
            this.name = name;
            this.host = host;
            this.secret = secret;
        }
    }

    /** The TVs in `move_to`, in order; a part that isn't "Name=http://<private IPv4>:<port>/<32 hex>" is left out. */
    static List<Target> targets(String setting) {
        List<Target> out = new ArrayList<>();
        if (setting == null) return out;
        for (String part : setting.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            String name = part.substring(0, eq).trim();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("http://(\\d{1,3}(?:\\.\\d{1,3}){3})(?::\\d{1,5})?/([0-9a-f]{32})/?")
                    .matcher(part.substring(eq + 1).trim());
            if (name.isEmpty() || !m.matches() || !privateIp(m.group(1))) continue;
            out.add(new Target(name, m.group(1), m.group(2)));
        }
        return out;
    }

    /** 10/8, 172.16/12, 192.168/16, written as numbers. */
    static boolean privateIp(String ip) {
        String[] p = ip.split("\\.");
        if (p.length != 4) return false;
        int[] n = new int[4];
        for (int i = 0; i < 4; i++) {
            n[i] = Integer.parseInt(p[i]);
            if (n[i] > 255) return false;
        }
        return n[0] == 10 || n[0] == 172 && n[1] >= 16 && n[1] <= 31 || n[0] == 192 && n[1] == 168;
    }

    /** The TV `said` means ("the bedroom" finds "Bedroom TV"); with one TV and nothing said, that one. Null: none. */
    static Target pick(List<Target> all, String said) {
        String want = said == null ? "" : said.trim().toLowerCase(Locale.ROOT).replaceFirst("^the ", "");
        if (want.isEmpty()) return all.size() == 1 ? all.get(0) : null;
        for (Target t : all) if (t.name.toLowerCase(Locale.ROOT).equals(want)) return t;
        for (Target t : all) {
            String n = t.name.toLowerCase(Locale.ROOT);
            if (n.contains(want) || want.contains(n)) return t;
        }
        return null;
    }

    /** POSTs `json` to that TV's tool `name`; its answer ({"failed":…,"result":…}). Off the UI thread. */
    static String call(Target t, String name, String json) throws IOException {
        InetAddress a = InetAddress.getByName(t.host);   // numbers only (targets checked): no lookup
        if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) throw new IOException("not on the home network");
        IOException last = null;
        for (int port = FIRST_PORT; port < FIRST_PORT + PORTS; port++) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(a, port), 1500);
                s.setSoTimeout(8000);
                byte[] body = json.getBytes(StandardCharsets.UTF_8);
                OutputStream out = s.getOutputStream();
                out.write(("POST /" + t.secret + "/tool/" + name + " HTTP/1.1\r\nHost: " + t.host + ":" + port
                        + "\r\nContent-Type: application/json\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                out.write(body);
                out.flush();
                String answer = read(s.getInputStream());
                int split = answer.indexOf("\r\n\r\n");
                String status = answer.substring(0, Math.max(0, answer.indexOf("\r\n")));
                if (status.contains(" 404 ")) {   // not its tool server here (or Phone Remote turned off there): the next port
                    last = new IOException("that TV's Phone Remote is off");
                    continue;
                }
                if (!status.contains(" 200 ") || split < 0) throw new IOException("that TV answered " + status);
                return answer.substring(split + 4);
            } catch (ConnectException | java.net.SocketTimeoutException e) {
                if (last == null) last = new IOException("that TV didn't answer (is it on, with Phone Remote on?)");
            }
        }
        throw last;
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[4096];
        int n;
        while ((n = in.read(b)) > 0) {
            out.write(b, 0, n);
            if (out.size() > MAX_ANSWER) throw new IOException("answer too long");
        }
        return out.toString("UTF-8");
    }

    /** The intent a Watch Next entry resumes with, only into `pkg` (an `intent:` URI naming another app is refused). */
    static android.content.Intent resume(String uri, String pkg) {
        if (uri == null || uri.isEmpty()) return null;
        try {
            android.content.Intent i = uri.startsWith("intent:")
                    ? android.content.Intent.parseUri(uri, android.content.Intent.URI_INTENT_SCHEME)
                    : new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(uri));
            if (i.getPackage() != null && !i.getPackage().equals(pkg)) return null;
            if (i.getComponent() != null && !i.getComponent().getPackageName().equals(pkg)) return null;
            i.setSelector(null);
            i.setPackage(pkg);
            return i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
        } catch (java.net.URISyntaxException | RuntimeException e) {
            return null;
        }
    }
}

package io.freemytv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Welly's tools for a computer on the home network: tools/tv_mcp.py turns them into an MCP server, so Claude (Claude
 * Code, Claude Desktop) can run the TV. The same secret as Phone Remote, and only while it's on (Forget Phones cuts the
 * computer off too). Runs in :home with Welly's own WellyTools, from port 7080:
 *   GET  /<secret>/tools          Welly's tool list (WellyTools.schema)
 *   POST /<secret>/tool/<name>    one call, its arguments as a JSON object; answers {"failed":…,"result":…}
 *   POST /<secret>/ask            Phone Remote's Ask Welly: {"q":…} to Welly's brain, nothing shown on the TV;
 *                                 answers {"reply":…,"mood":…,"error":…}
 * The secret can also come as "Authorization: Bearer <secret>", with the same paths minus the secret (/tools,
 * /tool/<name>, /ask), so it stays out of URLs and logs. A request from a web page (an Origin header) is answered only
 * from this TV's own Phone Remote page (another port, same address: CORS for that origin only); any other is 403, so a
 * site open in a browser at home can't reach the TV (DNS rebinding). Plain HTTP, like Phone Remote: only private
 * addresses are answered.
 */
final class ToolServer {
    static final int PORT = 7080;
    private static final int MAX_BODY = 4096, MAX_ANSWERING = 2;
    private static final long READ_FOR_NS = 10_000_000_000L;

    private final Context context;
    private final WellyTools tools;
    private final AtomicInteger answering = new AtomicInteger();
    private ServerSocket server;
    private volatile String secret;
    private BroadcastReceiver receiver;
    /** Welly's brain (WellyView.askAside), for the phone's Ask Welly. */
    volatile Asker asker;

    interface Asker {
        void ask(String words, WellyBrain.Listener listener);
    }

    ToolServer(Context c, WellyTools tools) {
        context = c.getApplicationContext();
        this.tools = tools;
    }

    /** Listens while Phone Remote is on, and follows Settings (PhoneRemote.ACTION) from then on. UI thread. */
    void start() {
        if (receiver == null) {
            receiver = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) { reload(); }
            };
            IntentFilter f = new IntentFilter(PhoneRemote.ACTION);
            try {
                if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED);
                else context.registerReceiver(receiver, f);
            } catch (RuntimeException e) {
                AppLog.w("tool server: " + e);
            }
        }
        reload();
    }

    void stop() {
        if (receiver != null) {
            try { context.unregisterReceiver(receiver); } catch (RuntimeException ignored) {}
            receiver = null;
        }
        close();
    }

    private synchronized void reload() {
        secret = PhoneRemote.secret(context);
        if (secret == null) close();
        else if (server == null) open();
    }

    private synchronized void open() {
        for (int port = PORT; port < PORT + 10 && server == null; port++) {
            try {
                server = new ServerSocket(port, 4);
            } catch (IOException ignored) {
            }
        }
        if (server == null) {
            AppLog.w("tool server: no free port");
            return;
        }
        final ServerSocket listening = server;
        Thread t = new Thread(() -> serve(listening), "ToolServer");
        t.setDaemon(true);
        t.start();
    }

    private synchronized void close() {
        if (server != null) {
            try { server.close(); } catch (IOException ignored) {}
            server = null;
        }
    }

    private void serve(ServerSocket listening) {
        while (!listening.isClosed()) {
            Socket socket;
            try {
                socket = listening.accept();
            } catch (IOException e) {
                break;
            }
            if (!PhoneRemote.privateAddress(socket.getInetAddress()) || answering.incrementAndGet() > MAX_ANSWERING) {
                if (PhoneRemote.privateAddress(socket.getInetAddress())) answering.decrementAndGet();
                try { socket.close(); } catch (IOException ignored) {}
                continue;
            }
            Thread t = new Thread(() -> answer(socket), "ToolServer answer");
            t.setDaemon(true);
            t.start();
        }
    }

    private void answer(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(5_000);
            handle(s.getInputStream(), s.getOutputStream());
        } catch (IOException | RuntimeException e) {
            // A computer that went away midway. Nothing may escape: :home's watchdog counts crashes.
        } finally {
            answering.decrementAndGet();
        }
    }

    private void handle(InputStream in, OutputStream out) throws IOException {
        String head = PhoneRemote.readHead(in, System.nanoTime() + READ_FOR_NS);
        if (head == null) return;
        String[] line = head.substring(0, Math.max(0, head.indexOf("\r\n"))).split(" ");
        String method = line.length > 1 ? line[0] : "", target = line.length > 1 ? line[1] : "";
        String origin = sameTv(head);
        if (origin == null && header(head, "origin") != null) {
            PhoneRemote.respond(out, "403 Forbidden", "text/plain", new byte[0]);
            return;
        }
        String s = secret;
        String route = s == null ? null : route(target, s);
        if (route == null && s != null && bearer(head, s)) route = route(target, "");
        if (route == null) {
            PhoneRemote.respond(out, "404 Not Found", "text/plain", new byte[0]);
            return;
        }
        String cors = origin == null ? "" : "Access-Control-Allow-Origin: " + origin + "\r\nVary: Origin\r\n";
        if (route.equals("tools")) {
            if (method.equals("GET")) json(out, "200 OK", WellyTools.schema().toString(), cors);
            else PhoneRemote.respond(out, "405 Method Not Allowed", "text/plain", new byte[0]);
            return;
        }
        if (!method.equals("POST")) {
            PhoneRemote.respond(out, "405 Method Not Allowed", "text/plain", new byte[0]);
            return;
        }
        int length = PhoneRemote.contentLength(head);
        if (length < 0 || length > MAX_BODY) {
            PhoneRemote.respond(out, "413 Payload Too Large", "text/plain", new byte[0]);
            return;
        }
        byte[] body = new byte[length];
        for (int n = 0; n < length; ) {
            int got = in.read(body, n, length - n);
            if (got < 0) throw new IOException("cut short");
            n += got;
        }
        JSONObject args;
        try {
            String text = new String(body, StandardCharsets.UTF_8).trim();
            args = text.isEmpty() ? new JSONObject() : new JSONObject(text);
        } catch (JSONException e) {
            PhoneRemote.respond(out, "400 Bad Request", "text/plain", new byte[0]);
            return;
        }
        if (route.equals("ask")) {
            json(out, "200 OK", ask(args.optString("q")).toString(), cors);
            return;
        }
        String name = route.substring("tool/".length());
        AppLog.w("tool server: " + name);   // the name only: arguments can be personal (a reminder's text)
        WellyTools.Result r = tools.run(name, args);
        json(out, "200 OK", "{\"failed\":" + r.failed + ",\"result\":" + r.json + "}", cors);
    }

    /** One question to Welly's brain, waited for here (the answer comes on the main thread). */
    private JSONObject ask(String q) {
        JSONObject o = new JSONObject();
        try {
            q = q.trim();
            Asker a = asker;
            if (q.isEmpty() || q.length() > 300 || a == null) return o.put("error", true);
            AppLog.w("tool server: ask");   // never the words
            java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            WellyBrain.Reply[] got = new WellyBrain.Reply[1];
            String words = q;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> a.ask(words, r -> {
                got[0] = r;
                done.countDown();
            }));
            if (!done.await(45, java.util.concurrent.TimeUnit.SECONDS) || got[0] == null) return o.put("error", true);
            return o.put("reply", got[0].text).put("mood", got[0].mood).put("error", got[0].error);
        } catch (JSONException | InterruptedException e) {
            return o;
        }
    }

    private static void json(OutputStream out, String status, String text, String extra) throws IOException {
        PhoneRemote.respond(out, status, "application/json; charset=utf-8", text.getBytes(StandardCharsets.UTF_8), extra);
    }

    /**
     * The request's Origin when it's a page on this same address (Phone Remote's, on its own port), so its script may
     * read the answer; else null. Pure, for tests.
     */
    static String sameTv(String head) {
        String origin = header(head, "origin"), host = header(head, "host");
        if (origin == null || host == null) return null;
        int colon = host.lastIndexOf(':');
        String name = colon > 0 ? host.substring(0, colon) : host;
        return origin.matches("http://" + java.util.regex.Pattern.quote(name) + ":\\d{1,5}") ? origin : null;
    }

    private static String header(String head, String name) {
        for (String line : head.split("\r\n")) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase(name)) return line.substring(colon + 1).trim();
        }
        return null;
    }

    /** Whether the request carries "Authorization: Bearer <secret>" (compared in constant time). Pure, for tests. */
    static boolean bearer(String head, String secret) {
        String auth = header(head, "authorization");
        if (auth == null || !auth.regionMatches(true, 0, "Bearer ", 0, 7) || secret.isEmpty()) return false;
        return java.security.MessageDigest.isEqual(auth.substring(7).trim().getBytes(StandardCharsets.UTF_8),
                secret.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * "tools", "tool/<name>", "ask", or null when the path isn't this TV's (wrong or old secret, or another shape). An
     * empty secret reads the paths that go with a Bearer header (/tools, /tool/<name>, /ask).
     */
    static String route(String target, String secret) {
        int query = target.indexOf('?');
        if (query >= 0) target = target.substring(0, query);
        String base = secret.isEmpty() ? "/" : "/" + secret + "/";
        if (!target.startsWith(base)) return null;
        String rest = target.substring(base.length());
        if (rest.equals("tools") || rest.equals("ask")) return rest;
        return rest.matches("tool/[a-z_]{1,24}") ? rest : null;
    }
}

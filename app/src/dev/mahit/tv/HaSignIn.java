package dev.mahit.tv;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Signing in to Home Assistant with a phone (its OAuth, with PKCE). The QR code opens a page here, on the TV's private
 * address and a random port, which sends the phone to Home Assistant's own sign-in; that brings the phone back here
 * with a code, which the TV swaps for a key. The password is typed only into Home Assistant's page: Welly never sees
 * it. One sign-in, 5 minutes, and only while its screen shows. The code and the key are never logged.
 */
final class HaSignIn {
    interface Listener {
        /** Off the main thread. Null when it's connected, else why not, for the phone. */
        String signedIn(HomeStore.Hub hub);
        void failed(Exception e);
        /** Five minutes went by. */
        void expired();
    }

    final String url;
    private final ServerSocket server;
    private final HomeDrivers.Found home;
    private final Listener listener;
    private final String client, path, state = random(16), verifier = random(48);
    private volatile boolean closed, used;

    HaSignIn(InetAddress lan, HomeDrivers.Found home, Listener listener) throws IOException {
        this.home = home;
        this.listener = listener;
        server = new ServerSocket(0, 8, lan);
        client = "http://" + lan.getHostAddress() + ":" + server.getLocalPort() + "/";
        path = "/" + random(9);
        url = client + path.substring(1);
        Thread t = new Thread(this::serve, "Home Assistant sign-in");
        t.setDaemon(true);
        t.start();
    }

    void close() {
        closed = true;
        try {
            server.close();
        } catch (IOException ignored) {
            // it was closed already
        }
    }

    /** Home Assistant's sign-in page, which comes back to `path`. */
    String authorize() {
        return (home.secure ? "https://" : "http://") + home.host + ":" + home.port + "/auth/authorize?" + HomeDrivers.form(
                "response_type", "code", "client_id", client, "redirect_uri", url, "state", state,
                "code_challenge", challenge(verifier), "code_challenge_method", "S256");
    }

    private void serve() {
        long until = System.nanoTime() + KeyPage.OPEN_FOR * 1_000_000L;
        try {
            while (!closed) {
                long left = (until - System.nanoTime()) / 1_000_000L;
                if (left <= 0) {
                    close();
                    listener.expired();
                    return;
                }
                server.setSoTimeout((int) Math.min(left, 30_000));
                try {
                    Socket s = server.accept();
                    Thread t = new Thread(() -> answer(s), "Home Assistant sign-in answer");
                    t.setDaemon(true);
                    t.start();
                } catch (SocketTimeoutException again) {
                    // the five minutes are checked above
                }
            }
        } catch (IOException e) {
            if (!closed) listener.failed(e);
        } finally {
            close();
        }
    }

    private void answer(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(10_000);
            String head = KeyPage.readHead(s.getInputStream(), System.nanoTime() + 15_000_000_000L);
            String[] line = head == null ? new String[0] : head.substring(0, head.indexOf("\r\n")).split(" ");
            if (line.length < 2 || !line[0].equals("GET")) return;
            handle(line[1], s.getOutputStream());
        } catch (IOException | RuntimeException e) {
            // A phone that went away: the page stays. Nothing may escape this thread (the watchdog would count it as ours).
        }
    }

    private void handle(String target, OutputStream out) throws IOException {
        int q = target.indexOf('?');
        String query = q < 0 ? "" : target.substring(q + 1);
        if (!(q < 0 ? target : target.substring(0, q)).equals(path)) {
            KeyPage.respond(out, "404 Not Found", "text/plain; charset=utf-8", "Not found".getBytes(StandardCharsets.UTF_8));
            return;
        }
        String code = KeyPage.field(query, "code");
        if (code.isEmpty()) {
            page(out, "<meta http-equiv=refresh content=\"0;url=" + KeyPage.esc(authorize()) + "\">", Ui.tr("Checking…"));
            return;
        }
        synchronized (this) {
            // Only the sign-in this page started, and only once.
            if (used || closed || !MessageDigest.isEqual(KeyPage.field(query, "state").getBytes(StandardCharsets.UTF_8), state.getBytes(StandardCharsets.UTF_8))) {
                page(out, "", Ui.tr("This code has expired."));
                return;
            }
            used = true;
        }
        String why;
        try {
            why = listener.signedIn(HomeDrivers.haPair(home, client, code, verifier));
        } catch (IOException e) {
            listener.failed(e);
            why = Ui.tr("Home Assistant didn’t answer. Try again on the TV.");
        }
        page(out, "", why == null ? Ui.tr("Connected. Now look at your TV.") : why);
        close();
    }

    private static void page(OutputStream out, String head, String text) throws IOException {
        KeyPage.respond(out, "200 OK", "text/html; charset=utf-8", ("<!doctype html><html lang=\"" + KeyPage.esc(Ui.language)
                + "\"><meta charset=utf-8><meta name=viewport content=\"width=device-width,initial-scale=1\">" + head
                + "<title>WellyTV</title><style>body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;"
                + "font:600 22px/1.4 system-ui,-apple-system,sans-serif;background:#1c1c1e;color:#f5f5f7;text-align:center}"
                + "p{padding:24px;max-width:20em}</style><p>" + KeyPage.esc(text) + "</html>").getBytes(StandardCharsets.UTF_8));
    }

    static String challenge(String verifier) {
        try {
            return url64(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    private static String random(int bytes) {
        byte[] b = new byte[bytes];
        new SecureRandom().nextBytes(b);
        return url64(b);
    }

    private static String url64(byte[] b) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
}

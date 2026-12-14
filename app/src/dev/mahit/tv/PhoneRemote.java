package dev.mahit.tv;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.os.Build;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Settings › System › Phone Remote (after couch-tv's): a phone on the home network becomes the remote. The page lives at
 * http://<the TV>:<port>/<secret>; the secret (128 random bits, in the QR code) is the only credential, so there is
 * nothing to pair, and Forget Phones makes a new one. It runs in the key service's process (:keys), and the keys go in
 * through that service's global actions (arrows and OK need Android 13; older TVs, a held OK, text and Enter go through
 * the TV's own ADB as `input`). Plain HTTP, like KeyPage: only phones with a private address are answered.
 */
final class PhoneRemote {
    static final String ACTION = "dev.mahit.tv.PHONE_REMOTE";
    static final int PORT = 7070;
    private static final String FILE = "phone-remote.txt", PORT_FILE = "phone-remote-port.txt";
    private static final int MAX_HEAD = 8192, MAX_BODY = 1024, MAX_ANSWERING = 4, MAX_TEXT = 200;
    private static final long READ_FOR_NS = 10_000_000_000L;
    private static final int SCREEN_WIDTH = 960, SCREEN_QUALITY = 70;

    // MARK: - State (Settings in :home writes it, :keys reads it)

    /** The secret while the remote is on, else null. */
    static String secret(Context c) {
        String s = read(new File(c.getFilesDir(), FILE));
        return s != null && s.matches("[0-9a-f]{32}") ? s : null;
    }

    /** On with a new secret (phones that had the old address stop working), or off. Then tells :keys. */
    static void set(Context c, boolean on) {
        File f = new File(c.getFilesDir(), FILE);
        if (on) {
            byte[] random = new byte[16];
            new SecureRandom().nextBytes(random);
            StringBuilder hex = new StringBuilder(32);
            for (byte b : random) hex.append(String.format("%02x", b & 0xff));
            write(f, hex.toString());
        } else if (f.exists() && !f.delete()) {
            AppLog.w("phone remote: could not turn off");
        }
        c.sendBroadcast(new Intent(ACTION).setPackage(HomeMode.PKG));
    }

    /** The phone's address, once the server listens; null while it doesn't (off, or the key service isn't running). */
    static String url(Context c) {
        String secret = secret(c), port = read(new File(c.getFilesDir(), PORT_FILE));
        InetAddress lan = KeyPage.lanAddress(c);
        if (secret == null || port == null || !port.matches("\\d{1,5}") || lan == null) return null;
        return "http://" + lan.getHostAddress() + ":" + port + "/" + secret;
    }

    // MARK: - The server (:keys)

    private static AccessibilityService service;
    private static ServerSocket server;
    private static volatile String secret;
    private static final AtomicInteger answering = new AtomicInteger();
    private static final ExecutorService adbWorker = Executors.newSingleThreadExecutor();
    private static BroadcastReceiver receiver;

    /** RemoteKeys.serviceStarted: listens if it's on, and follows Settings from then on. */
    static synchronized void start(AccessibilityService s) {
        service = s;
        if (receiver == null) {
            receiver = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) { reload(); }
            };
            IntentFilter f = new IntentFilter(ACTION);
            try {
                if (Build.VERSION.SDK_INT >= 33) s.registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED);
                else s.registerReceiver(receiver, f);
            } catch (RuntimeException e) {
                AppLog.w("phone remote: " + e);
            }
        }
        reload();
    }

    static synchronized void stop() {
        if (service != null && receiver != null) {
            try { service.unregisterReceiver(receiver); } catch (RuntimeException ignored) {}
        }
        receiver = null;
        close();
        service = null;
    }

    private static synchronized void reload() {
        if (service == null) return;
        secret = secret(service);
        if (secret == null) close();
        else if (server == null) open();
    }

    private static void open() {
        for (int port = PORT; port < PORT + 10 && server == null; port++) {
            try {
                server = new ServerSocket(port, 8);   // every address: the TV's own can change; answer() checks the phone's
            } catch (IOException ignored) {
            }
        }
        if (server == null) {
            AppLog.w("phone remote: no free port");
            return;
        }
        write(new File(service.getFilesDir(), PORT_FILE), String.valueOf(server.getLocalPort()));
        final ServerSocket listening = server;
        Thread t = new Thread(() -> serve(listening), "PhoneRemote");
        t.setDaemon(true);
        t.start();
        AppLog.w("phone remote: listening on " + server.getLocalPort());
    }

    private static void close() {
        if (server != null) {
            try { server.close(); } catch (IOException ignored) {}
            server = null;
        }
        if (service != null) new File(service.getFilesDir(), PORT_FILE).delete();
    }

    private static void serve(ServerSocket listening) {
        while (!listening.isClosed()) {
            Socket socket;
            try {
                socket = listening.accept();
            } catch (IOException e) {
                break;
            }
            boolean busy = false;
            if (privateAddress(socket.getInetAddress()) && answering.incrementAndGet() > MAX_ANSWERING) {
                answering.decrementAndGet();
                busy = true;
            }
            if (busy || !privateAddress(socket.getInetAddress())) {
                try { socket.close(); } catch (IOException ignored) {}
                continue;
            }
            Thread t = new Thread(() -> answer(socket), "PhoneRemote answer");
            t.setDaemon(true);
            t.start();
        }
    }

    /** A phone on the home network (10/8, 172.16/12, 192.168/16), never one from the internet through a forwarded port. */
    static boolean privateAddress(InetAddress a) {
        return a instanceof Inet4Address && a.isSiteLocalAddress();
    }

    private static void answer(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(5_000);
            handle(s.getInputStream(), s.getOutputStream(), System.nanoTime() + READ_FOR_NS);
        } catch (IOException | RuntimeException e) {
            // A phone that went away midway. Nothing may escape: a crash here would stop the remote's key service.
        } finally {
            answering.decrementAndGet();
        }
    }

    private static void handle(InputStream in, OutputStream out, long deadline) throws IOException {
        String head = readHead(in, deadline);
        if (head == null) return;
        String[] line = head.substring(0, Math.max(0, head.indexOf("\r\n"))).split(" ");
        String method = line.length > 1 ? line[0] : "", target = line.length > 1 ? line[1] : "";
        String s = secret;
        String action = s == null ? null : route(target, s);
        if (action == null) {
            respond(out, "404 Not Found", "text/plain", new byte[0]);
            return;
        }
        if (action.isEmpty()) {
            if (method.equals("GET")) respond(out, "200 OK", "text/html; charset=utf-8", page());
            else respond(out, "405 Method Not Allowed", "text/plain", new byte[0]);
            return;
        }
        if (action.equals("screen") && method.equals("GET")) {   // DuoRemote's mirror polls this
            byte[] jpeg = frame(PhoneRemote::capture);
            if (jpeg != null) respond(out, "200 OK", "image/jpeg", jpeg);
            else respond(out, "503 Service Unavailable", "text/plain", new byte[0]);
            return;
        }
        if (!method.equals("POST")) {
            respond(out, "405 Method Not Allowed", "text/plain", new byte[0]);
            return;
        }
        int length = contentLength(head);
        if (length < 0 || length > MAX_BODY) {
            respond(out, "413 Payload Too Large", "text/plain", new byte[0]);
            return;
        }
        byte[] body = new byte[length];
        for (int n = 0; n < length; ) {
            int got = in.read(body, n, length - n);
            if (got < 0 || System.nanoTime() > deadline) throw new IOException("cut short");
            n += got;
        }
        if (action.equals("doorbell")) {   // Home Assistant's doorbell automation (Doorbell)
            String[] ring = Doorbell.parse(new String(body, StandardCharsets.UTF_8));
            if (ring != null) RemoteKeys.doorbell(ring[0], ring[1]);
            respond(out, ring != null ? "204 No Content" : "400 Bad Request", "text/plain", new byte[0]);
            return;
        }
        boolean done = action.equals("text") ? text(new String(body, StandardCharsets.UTF_8)) : key(action);
        respond(out, done ? "204 No Content" : "400 Bad Request", "text/plain", new byte[0]);
    }

    /** "" for the page, "text", a key's name, or null when the path isn't this TV's (wrong or old secret). */
    static String route(String target, String secret) {
        int query = target.indexOf('?');
        if (query >= 0) target = target.substring(0, query);
        String base = "/" + secret;
        if (target.equals(base) || target.equals(base + "/")) return "";
        if (!target.startsWith(base + "/")) return null;
        String rest = target.substring(base.length() + 1);
        return rest.matches("[a-z]{1,10}") ? rest : null;
    }

    // MARK: - The keys

    /** One press from the phone. False for a name it doesn't know. */
    private static boolean key(String name) {
        AccessibilityService s = service;
        if (s == null) return false;
        switch (name) {
            case "up": return dpad(s, 16, KeyEvent.KEYCODE_DPAD_UP);       // GLOBAL_ACTION_DPAD_UP (API 33)
            case "down": return dpad(s, 17, KeyEvent.KEYCODE_DPAD_DOWN);
            case "left": return dpad(s, 18, KeyEvent.KEYCODE_DPAD_LEFT);
            case "right": return dpad(s, 19, KeyEvent.KEYCODE_DPAD_RIGHT);
            case "ok": return dpad(s, 20, KeyEvent.KEYCODE_DPAD_CENTER);
            case "hold": return input(s, "input keyevent --longpress " + KeyEvent.KEYCODE_DPAD_CENTER);
            case "enter": return input(s, "input keyevent " + KeyEvent.KEYCODE_ENTER);
            case "back": return s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
            case "home": return s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
            case "play": return media(s, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            case "volup": RemoteKeys.phoneVolume(s, AudioManager.ADJUST_RAISE); return true;
            case "voldown": RemoteKeys.phoneVolume(s, AudioManager.ADJUST_LOWER); return true;
            case "mute": RemoteKeys.phoneVolume(s, AudioManager.ADJUST_TOGGLE_MUTE); return true;
            case "wakeup": return input(s, "input keyevent " + KeyEvent.KEYCODE_WAKEUP);   // DuoRemote's Turn On, in a networked standby
            default: return false;
        }
    }

    private static boolean dpad(AccessibilityService s, int action, int keyCode) {
        if (Build.VERSION.SDK_INT >= 33) return s.performGlobalAction(action);
        return input(s, "input keyevent " + keyCode);
    }

    private static boolean media(Context c, int keyCode) {
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return false;
        long now = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
        return true;
    }

    /** Text from the phone's keyboard into the field that has the focus, as `input text`. */
    private static boolean text(String typed) {
        String safe = inputText(typed);
        return !safe.isEmpty() && service != null && input(service, "input text '" + safe + "'");
    }

    /**
     * What `input text` may get inside single quotes: printable ASCII only, without ' (it would end the quotes) and %
     * (input reads %s as a space), spaces as %s, at most MAX_TEXT characters.
     */
    static String inputText(String typed) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < typed.length() && b.length() < MAX_TEXT; i++) {
            char ch = typed.charAt(i);
            if (ch == ' ') b.append("%s");
            else if (ch > ' ' && ch < 127 && ch != '\'' && ch != '%') b.append(ch);
        }
        return b.toString();
    }

    /** A fixed command through the TV's own ADB, in order, off the request's thread. */
    private static boolean input(Context c, String command) {
        final Context app = c.getApplicationContext();
        adbWorker.execute(() -> {
            try (Adb adb = Adb.connect(app, 5_000, null)) {
                adb.shell(command);
            } catch (IOException | RuntimeException e) {
                AppLog.w("phone remote: " + e.getMessage());
            }
        });
        return true;
    }

    // MARK: - The screen (DuoRemote's mirror)

    private static final ReentrantLock capturing = new ReentrantLock();
    private static volatile byte[] lastFrame;

    /**
     * One capture at a time: a request that comes in during one gets the last frame instead of starting another (it
     * waits only when there's no frame yet). Null when the capture failed.
     */
    static byte[] frame(Callable<byte[]> capture) {
        if (!capturing.tryLock()) {
            byte[] last = lastFrame;
            if (last != null) return last;
            capturing.lock();
        }
        try {
            byte[] f = capture.call();
            if (f != null) lastFrame = f;
            return f;
        } catch (Exception e) {
            return null;
        } finally {
            capturing.unlock();
        }
    }

    /**
     * The TV's picture through its own ADB (`screencap`), as a JPEG about 960 px wide. DRM video (Netflix and the
     * like) comes out black: Android keeps secure layers out of every screenshot. Null when it can't.
     */
    private static byte[] capture() {
        AccessibilityService s = service;
        if (s == null) return null;
        try {
            byte[] png;
            try (Adb adb = Adb.connect(s.getApplicationContext(), 5_000, null)) {
                png = adb.exec("screencap -p");
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(png, 0, png.length, o);
            if (o.outWidth <= 0) throw new IOException("screencap gave no picture");
            o.inJustDecodeBounds = false;
            o.inSampleSize = Math.max(1, o.outWidth / SCREEN_WIDTH);   // 1920 → 960 while decoding, 4K → 960
            Bitmap b = BitmapFactory.decodeByteArray(png, 0, png.length, o);
            if (b == null) throw new IOException("screencap's picture didn't decode");
            if (b.getWidth() > SCREEN_WIDTH) {
                Bitmap scaled = Bitmap.createScaledBitmap(b, SCREEN_WIDTH, b.getHeight() * SCREEN_WIDTH / b.getWidth(), true);
                b.recycle();
                b = scaled;
            }
            ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, SCREEN_QUALITY, jpeg);
            b.recycle();
            return jpeg.toByteArray();
        } catch (IOException | RuntimeException e) {
            AppLog.w("phone remote screen: " + e.getMessage());
            return null;
        }
    }

    // MARK: - HTTP (as KeyPage's)

    static String readHead(InputStream in, long deadline) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int matched = 0, b;
        while (matched < 4 && (b = in.read()) >= 0) {
            if (head.size() >= MAX_HEAD || System.nanoTime() > deadline) return null;
            head.write(b);
            matched = (b == '\r' && (matched == 0 || matched == 2)) || (b == '\n' && (matched == 1 || matched == 3)) ? matched + 1
                    : b == '\r' ? 1 : 0;
        }
        return matched == 4 ? head.toString(StandardCharsets.ISO_8859_1.name()) : null;
    }

    static int contentLength(String head) {
        for (String h : head.split("\r\n")) {
            int colon = h.indexOf(':');
            if (colon > 0 && h.substring(0, colon).trim().equalsIgnoreCase("Content-Length")) {
                try {
                    return Integer.parseInt(h.substring(colon + 1).trim());
                } catch (NumberFormatException e) {
                    return -1;
                }
            }
        }
        return 0;   // a POST without a body (a key)
    }

    static void respond(OutputStream out, String status, String type, byte[] body) throws IOException {
        respond(out, status, type, body, "");
    }

    /** `extra`: more header lines, each ending in CRLF (ToolServer's CORS for this TV's own page). */
    static void respond(OutputStream out, String status, String type, byte[] body, String extra) throws IOException {
        String head = "HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length + "\r\n" + extra
                + "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff"
                + "\r\nX-Frame-Options: DENY\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    // MARK: - The page

    private static byte[] page() throws IOException {
        Context c = service;
        if (c == null) throw new IOException("stopped");
        String html;
        try (InputStream in = c.getAssets().open("phone-remote.html")) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) b.write(buffer, 0, n);
            html = b.toString("UTF-8");
        }
        return html.replace("{lang}", esc(Ui.language))
                .replace("{title}", esc(Prefs.tvName().isEmpty() ? Ui.tr("Phone Remote") : Prefs.tvName()))
                .replace("{swipe}", esc(Ui.tr("Swipe to move, tap to select, hold for more")))
                .replace("{back}", esc(Ui.tr("Back")))
                .replace("{home}", esc(Ui.tr("Home")))
                .replace("{play}", esc(Ui.tr("Play/Pause")))
                .replace("{volup}", esc(Ui.tr("Volume Up")))
                .replace("{voldown}", esc(Ui.tr("Volume Down")))
                .replace("{mute}", esc(Ui.tr("Mute")))
                .replace("{type}", esc(Ui.tr("Type on the TV")))
                .replace("{send}", esc(Ui.tr("Send")))
                .replace("{offline}", esc(Ui.tr("Can’t reach the TV. Is the phone on the same Wi-Fi?")))
                .replace("{lights}", esc(Ui.tr("Lights")))
                .replace("{askwelly}", esc(Ui.tr("Ask Welly…")))
                .replace("{thinking}", esc(Ui.tr("Thinking it over…")))
                .replace("{noanswer}", esc(Ui.tr("Welly isn’t answering. Try again.")))
                .getBytes(StandardCharsets.UTF_8);
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    // MARK: - Files

    private static String read(File f) {
        try (InputStream in = new java.io.FileInputStream(f)) {
            byte[] b = new byte[64];
            int n = in.read(b);
            return n > 0 ? new String(b, 0, n, StandardCharsets.US_ASCII).trim() : null;
        } catch (IOException e) {
            return null;
        }
    }

    private static void write(File f, String text) {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.US_ASCII));
            out.getFD().sync();
        } catch (IOException e) {
            AppLog.w("phone remote: " + e.getMessage());
            return;
        }
        if (!tmp.renameTo(f)) AppLog.w("phone remote: could not save " + f.getName());
    }
}

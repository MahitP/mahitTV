package dev.mahit.tv;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A printer on the home network, read over IPP (port 631, what AirPrint and IPP Everywhere printers answer): whether it's
 * ready, and how much ink or toner is left. Read only: nothing is ever printed or changed. Not a SmartHome.Device, so
 * nothing that switches lights can reach it. `parse` and `request` are plain, checked by tools/PrinterTest.java.
 */
final class Printer {
    private Printer() {}

    static final int PORT = 631;
    private static final String PATH = "/ipp/print";
    private static final long EVERY_MS = 6 * 60 * 60 * 1000L;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Map<String, Status> LAST = new HashMap<>();   // by accessory id: what it said last
    private static volatile boolean running;

    static final class Status {
        int state = 3;                 // 3 idle, 4 printing, 5 stopped (IPP's printer-state)
        String model = "", uuid = "";
        final List<String> reasons = new ArrayList<>(), names = new ArrayList<>();
        final List<Integer> levels = new ArrayList<>(), lows = new ArrayList<>();

        boolean has(String reason) {
            return reasons.contains(reason);
        }

        /** The markers at or under their low mark (a level under 0: the printer can't tell). */
        List<Integer> low() {
            List<Integer> out = new ArrayList<>();
            for (int i = 0; i < levels.size(); i++) {
                int low = i < lows.size() ? lows.get(i) : 10;
                if (levels.get(i) >= 0 && levels.get(i) <= low) out.add(i);
            }
            return out;
        }

        /** The lowest known level, or -1. */
        int least() {
            int least = -1;
            for (int l : levels) if (l >= 0 && (least < 0 || l < least)) least = l;
            return least;
        }

        /** What the tile says, in a few words. */
        String line() {
            if (has("media-jam")) return Ui.tr("Paper jam");
            if (has("media-empty") || has("media-needed")) return Ui.tr("Out of paper");
            if (has("marker-supply-empty")) return Ui.tr("Out of ink");
            String now = state == 4 ? Ui.tr("Printing") : state == 5 ? Ui.tr("Needs attention") : !low().isEmpty() ? Ui.tr("Low ink") : Ui.tr("Ready");
            int least = least();
            return least < 0 ? now : now + "  ·  " + Ui.trf("Ink {percent}", "percent", AccessoryGrid.percent(least));
        }
    }

    // MARK: - IPP

    /** A Get-Printer-Attributes request: only the attributes read below. Every byte is under 0x80, so it travels as text. */
    static byte[] request(String host) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(2);
        b.write(0);                                  // IPP 2.0
        b.write(0);
        b.write(0x0B);                               // Get-Printer-Attributes
        b.write(0);
        b.write(0);
        b.write(0);
        b.write(1);                                  // request id
        b.write(0x01);                               // operation attributes
        value(b, 0x47, "attributes-charset", "utf-8");
        value(b, 0x48, "attributes-natural-language", "en");
        value(b, 0x45, "printer-uri", "ipp://" + host + ":" + PORT + PATH);
        String[] want = {"printer-state", "printer-state-reasons", "printer-make-and-model", "printer-uuid",
                "marker-names", "marker-levels", "marker-low-levels"};
        for (int i = 0; i < want.length; i++) value(b, 0x44, i == 0 ? "requested-attributes" : "", want[i]);
        b.write(0x03);                               // end
        return b.toByteArray();
    }

    private static void value(ByteArrayOutputStream b, int tag, String name, String value) {
        byte[] n = name.getBytes(StandardCharsets.US_ASCII), v = value.getBytes(StandardCharsets.UTF_8);
        b.write(tag);
        b.write(n.length >> 8);
        b.write(n.length);
        b.write(n, 0, n.length);
        b.write(v.length >> 8);
        b.write(v.length);
        b.write(v, 0, v.length);
    }

    /** The printer's answer, as attribute → values (integers and enums as decimal text). */
    static Map<String, List<String>> attributes(byte[] d) throws IOException {
        if (d.length < 9) throw new IOException("not IPP");
        if ((d[2] & 0xFF) != 0) throw new IOException("IPP status " + ((d[2] & 0xFF) << 8 | d[3] & 0xFF));   // 0x00xx: ok
        Map<String, List<String>> out = new LinkedHashMap<>();
        String last = null;
        int i = 8;
        while (i < d.length) {
            int tag = d[i++] & 0xFF;
            if (tag == 0x03) return out;
            if (tag < 0x10) continue;                  // the next group
            if (i + 2 > d.length) break;
            int n = (d[i] & 0xFF) << 8 | d[i + 1] & 0xFF;
            i += 2;
            if (i + n + 2 > d.length) break;
            String name = new String(d, i, n, StandardCharsets.UTF_8);
            i += n;
            int m = (d[i] & 0xFF) << 8 | d[i + 1] & 0xFF;
            i += 2;
            if (i + m > d.length) break;
            String value = (tag == 0x21 || tag == 0x23) && m == 4
                    ? String.valueOf((d[i] & 0xFF) << 24 | (d[i + 1] & 0xFF) << 16 | (d[i + 2] & 0xFF) << 8 | d[i + 3] & 0xFF)
                    : new String(d, i, m, StandardCharsets.UTF_8);
            i += m;
            if (!name.isEmpty()) last = name;
            if (last == null) continue;
            if (!out.containsKey(last)) out.put(last, new ArrayList<>());
            out.get(last).add(value);
        }
        throw new IOException("cut short");
    }

    static Status parse(byte[] d) throws IOException {
        Map<String, List<String>> a = attributes(d);
        if (!a.containsKey("printer-state")) throw new IOException("not a printer");
        Status s = new Status();
        s.state = number(a.get("printer-state").get(0), 3);
        s.model = HomeStore.clean(first(a, "printer-make-and-model"));
        s.uuid = first(a, "printer-uuid").replaceFirst("(?i)^urn:uuid:", "");
        for (String r : list(a, "printer-state-reasons")) {
            // -report is only information: Epsons say media-empty-report with paper in
            if (!r.equals("none") && !r.endsWith("-report")) s.reasons.add(r.replaceFirst("-(warning|error)$", ""));
        }
        s.names.addAll(list(a, "marker-names"));
        for (String l : list(a, "marker-levels")) s.levels.add(number(l, -1));
        for (String l : list(a, "marker-low-levels")) s.lows.add(number(l, 10));
        while (s.names.size() < s.levels.size()) s.names.add("");
        return s;
    }

    private static List<String> list(Map<String, List<String>> a, String name) {
        return a.containsKey(name) ? a.get(name) : new ArrayList<>();
    }

    private static String first(Map<String, List<String>> a, String name) {
        List<String> l = list(a, name);
        return l.isEmpty() ? "" : l.get(0);
    }

    private static int number(String s, int otherwise) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    /** Asks the printer at this address (blocks: never on the main thread). */
    static Status read(String host) throws IOException {
        String body = new String(request(host), StandardCharsets.US_ASCII);
        Lan.Reply r = Lan.http(host, PORT, null, "POST", PATH, body, Lan.SMALL, "Content-Type", "application/ipp", "Accept", "application/ipp");
        // 426: it only talks over TLS (Epson). shortcut: any certificate is taken, since nothing secret is sent and
        // only ink levels come back; pin it (as hubs are) if a printer ever gets a setting that changes something.
        if (r.code == 426) r = Lan.http(host, PORT, "", "POST", PATH, body, Lan.SMALL, "Content-Type", "application/ipp", "Accept", "application/ipp");
        if (r.code < 200 || r.code > 299) throw new IOException("HTTP " + r.code);
        return parse(r.raw);
    }

    /** What a search turns up at this address, or an IOException: not a printer. */
    static HomeDrivers.Found found(String host) throws IOException {
        Status s = read(host);
        HomeDrivers.Found f = new HomeDrivers.Found();
        f.brand = HomeDrivers.IPP;
        f.uid = s.uuid.isEmpty() ? host : s.uuid;
        f.host = host;
        f.port = PORT;
        f.name = s.model.isEmpty() ? Ui.tr("Printer") : s.model;
        f.show = HomeStore.PRINTER;
        return f;
    }

    // MARK: - Remembered

    static synchronized Status last(String id) {
        return LAST.get(id);
    }

    /** Reads it now and keeps what it said; null when it didn't answer. */
    static Status refresh(HomeStore.Accessory a) {
        try {
            Status s = read(a.host);
            synchronized (Printer.class) {
                LAST.put(a.id, s);
            }
            return s;
        } catch (IOException | RuntimeException e) {
            synchronized (Printer.class) {
                LAST.remove(a.id);
            }
            return null;
        }
    }

    /**
     * On the home screen's resume, every 6 hours at most: each printer is read, and a marker that just went low is said
     * once, in Notifications and on the screen, until it's refilled.
     */
    static void checkIfDue(Context c) {
        if (running) return;
        Context app = c.getApplicationContext();
        File stamp = new File(app.getFilesDir(), "printer-check");
        if (Math.abs(System.currentTimeMillis() - stamp.lastModified()) < EVERY_MS) return;   // 0 when never
        List<HomeStore.Accessory> printers = new ArrayList<>();
        for (HomeStore.Accessory a : SmartHome.store(app).accessories()) if (a.show.equals(HomeStore.PRINTER)) printers.add(a);
        if (printers.isEmpty()) return;
        running = true;
        stamp.setLastModified(System.currentTimeMillis());
        WORKER.execute(() -> {
            try {
                File f = new File(app.getFilesDir(), "printer-warned.txt");
                Set<String> warned = new HashSet<>();
                if (f.exists()) warned.addAll(Files.readAllLines(f.toPath(), StandardCharsets.UTF_8));
                Set<String> now = new HashSet<>(warned);
                List<String> say = new ArrayList<>();
                for (HomeStore.Accessory a : printers) {
                    Status s = refresh(a);
                    if (s == null) continue;   // off: what it said before stands
                    List<Integer> low = s.low();
                    List<String> fresh = new ArrayList<>();
                    for (int i = 0; i < s.levels.size(); i++) {
                        String key = a.id + "|" + i;
                        if (!low.contains(i)) now.remove(key);               // refilled
                        else if (now.add(key)) fresh.add(s.names.get(i).isEmpty() ? Ui.tr("ink") : s.names.get(i));
                    }
                    if (!fresh.isEmpty()) say.add(Ui.trf("{printer} is low on {ink}", "printer", a.name, "ink", String.join(", ", fresh)));
                }
                if (!now.equals(warned)) {
                    try (FileWriter w = new FileWriter(f)) {
                        for (String k : now) w.write(k + "\n");
                    }
                }
                for (String s : say) Inbox.add(app, s);
                if (!say.isEmpty()) new Handler(Looper.getMainLooper()).post(() -> Pill.show(app, say.get(0)));
            } catch (IOException | RuntimeException e) {
                AppLog.w("printer: " + e.getClass().getSimpleName());
            } finally {
                running = false;
            }
        });
    }

    /** For a sheet: each ink's name and level, in the printer's own words. */
    static List<String[]> inks(Status s) {
        List<String[]> out = new ArrayList<>();
        for (int i = 0; i < s.levels.size(); i++) {
            int l = s.levels.get(i);
            out.add(new String[] {s.names.get(i).isEmpty() ? Ui.tr("Ink") : s.names.get(i), l >= 0 ? AccessoryGrid.percent(l) : "…"});
        }
        return out;
    }
}

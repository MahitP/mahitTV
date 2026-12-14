package io.freemytv;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Moving the TV from io.freemytv to Welly (docs/notes/WELLY-PLAN.md phase 7, tools/move_to_welly.py): what moves, as a
 * zip of paths under the app's data folder. One last io.freemytv build packs it (`content read` of its Secrets'
 * "export", adb's shell only); Welly unpacks it (MoveIn). Plain Java, so main's tools/WellyMoveTest.java runs it on the Mac.
 *
 * What moves: the settings (without the TMDB and Watchmode keys), every profile's own settings (Dock, folders, history,
 * My List), the Kasa lights it found, reminders, App Lock, the remote's buttons, the TV's name, the glow, bedtime and
 * brightness, Welly's memory, My Photos, Clock Scenes, Your Cards and imported history. Never: the keys (secrets/),
 * Claude's computers (claude/), Trakt's tokens, Phone Remote's secret, what the switch turned off (home-state.json),
 * caches and logs.
 */
final class WellyMove {
    private WellyMove() {}

    /** A path, a folder (ends with "/", everything under it) or a prefix (ends with "_", files in that folder). */
    static final List<String> MOVES = Arrays.asList(
            "shared_prefs/settings.xml", "shared_prefs/kasa.xml", "shared_prefs/profile_",
            "files/reminders.txt", "files/locked-apps.txt", "files/remote-keys.txt", "files/tv-name.txt",
            "files/glow.txt", "files/bedtime.txt", "files/brightness.txt",
            "files/welly/", "files/photos/", "files/scenes/", "files/cards/", "files/history/");

    /** The settings that are keys: they never leave the TV (typed again, or sent with tools/send_key.py). */
    static final List<String> KEYS = Arrays.asList("tmdbKey", "watchmodeKey");

    /** The app's ID before Welly, and Welly's: a moved file that names the app names it again. */
    static final String OLD_ID = "io.freemytv", NEW_ID = "dev.mahit.tv";

    static boolean text(String name) {
        return name.endsWith(".xml") || name.endsWith(".txt") || name.endsWith(".json");
    }

    private static final int MAX_BYTES = 64 << 20;   // one entry: a photo is about 300 KB, a scene a few MB

    /** Whether `name` (a zip entry) is one of MOVES: no "..", no hidden or half-written file, nothing else. */
    static boolean allowed(String name) {
        if (name == null || name.isEmpty() || name.startsWith("/") || name.contains("\\") || name.endsWith("/")) return false;
        for (String part : name.split("/")) {
            if (part.isEmpty() || part.startsWith(".") || part.equals("..")) return false;
        }
        if (name.endsWith(".tmp") || name.endsWith(".part")) return false;
        for (String m : MOVES) {
            if (m.endsWith("/") ? name.startsWith(m)
                    : m.endsWith("_") ? name.startsWith(m) && name.endsWith(".xml") && name.indexOf('/', m.length()) < 0
                    : name.equals(m)) {
                return true;
            }
        }
        return false;
    }

    /** settings.xml without KEYS' entries. */
    static String withoutKeys(String xml) {
        for (String k : KEYS) xml = xml.replaceAll("(?s)[ \\t]*<string name=\"" + k + "\">.*?</string>\\R?", "");
        return xml;
    }

    /** Writes the zip of what moves from `data` (the app's data folder); the number of files. */
    static int pack(File data, OutputStream out) throws IOException {
        List<String> names = new ArrayList<>();
        for (String m : MOVES) {
            if (m.endsWith("/")) {
                walk(new File(data, m), m, names);
            } else if (m.endsWith("_")) {
                int slash = m.lastIndexOf('/');
                File[] all = new File(data, m.substring(0, slash)).listFiles();
                if (all != null) for (File f : all) {
                    if (f.isFile() && f.getName().startsWith(m.substring(slash + 1))) names.add(m.substring(0, slash + 1) + f.getName());
                }
            } else if (new File(data, m).isFile()) {
                names.add(m);
            }
        }
        int n = 0;
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (String name : names) {
                if (!allowed(name)) continue;
                byte[] bytes = Files.readAllBytes(new File(data, name).toPath());
                if (name.equals("shared_prefs/settings.xml")) {
                    bytes = withoutKeys(new String(bytes, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
                }
                zip.putNextEntry(new ZipEntry(name));
                zip.write(bytes);
                zip.closeEntry();
                n++;
            }
        }
        return n;
    }

    private static void walk(File dir, String prefix, List<String> names) {
        File[] all = dir.listFiles();
        if (all == null) return;
        Arrays.sort(all);
        for (File f : all) {
            if (f.isDirectory()) walk(f, prefix + f.getName() + "/", names);
            else if (f.isFile()) names.add(prefix + f.getName());
        }
    }

    /**
     * Puts what `zip` holds into `data`, each file written whole under a hidden name first; entries that aren't
     * allowed() are skipped, the settings' keys dropped again, and the old ID in text files becomes Welly's. The number
     * of files written.
     */
    static int unpack(InputStream zip, File data) throws IOException {
        int n = 0;
        try (ZipInputStream in = new ZipInputStream(zip)) {
            byte[] buf = new byte[64 * 1024];
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                String name = e.getName();
                if (e.isDirectory() || !allowed(name)) continue;
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                for (int r; (r = in.read(buf)) > 0; ) {
                    bytes.write(buf, 0, r);
                    if (bytes.size() > MAX_BYTES) throw new IOException(name + " is too big");
                }
                byte[] body = bytes.toByteArray();
                if (text(name)) {
                    String t = new String(body, StandardCharsets.UTF_8).replace(OLD_ID, NEW_ID);   // e.g. "io.freemytv.settings"
                    if (name.equals("shared_prefs/settings.xml")) t = withoutKeys(t);
                    body = t.getBytes(StandardCharsets.UTF_8);
                }
                File out = new File(data, name), dir = out.getParentFile(), part = new File(dir, "." + out.getName() + ".move");
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("can't create " + dir);
                try (FileOutputStream os = new FileOutputStream(part)) {
                    os.write(body);
                }
                if (!part.renameTo(out)) {
                    part.delete();
                    throw new IOException("can't write " + name);
                }
                n++;
            }
        }
        return n;
    }

    static int unpack(File zip, File data) throws IOException {
        try (InputStream in = new FileInputStream(zip)) {
            return unpack(in, data);
        }
    }
}

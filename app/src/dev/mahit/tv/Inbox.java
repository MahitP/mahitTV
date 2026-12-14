package dev.mahit.tv;

import android.content.Context;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Notifications: what showed once and was gone (a reminder, the doorbell, an update ready, a low battery), kept in one
 * small file every process writes (as reminders.txt): "epoch ms<TAB>text" a line, newest last. Control Center's
 * Notifications card shows how many came since it was last opened, and OK lists the latest.
 */
final class Inbox {
    private Inbox() {}

    static final int MAX = 30, SHOWN = 4;   // the sheet shows 5 lines
    private static final String FILE = "inbox.txt", READ = "inbox-read";

    static final class Note {
        final long at;
        final String text;

        Note(long at, String text) {
            this.at = at;
            this.text = text;
        }
    }

    static void add(Context c, String text) {
        String t = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) return;
        SharedFiles.locked(c, FILE, () -> append(c, t));
    }

    private static void append(Context c, String t) {
        List<Note> all = read(c);
        all.add(new Note(System.currentTimeMillis(), t));
        while (all.size() > MAX) all.remove(0);
        File f = new File(c.getFilesDir(), FILE), tmp = new File(c.getFilesDir(), FILE + ".tmp");
        try (FileWriter w = new FileWriter(tmp)) {
            for (Note n : all) w.write(n.at + "\t" + n.text + "\n");
        } catch (IOException e) {
            AppLog.w("inbox: " + e.getMessage());
            return;
        }
        if (!tmp.renameTo(f)) AppLog.w("inbox: not saved");
    }

    /** Oldest first. */
    static synchronized List<Note> read(Context c) {
        List<Note> out = new ArrayList<>();
        File f = new File(c.getFilesDir(), FILE);
        if (!f.isFile()) return out;
        try {
            for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                try {
                    out.add(new Note(Long.parseLong(line.substring(0, tab)), line.substring(tab + 1)));
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (IOException e) {
            AppLog.w("inbox: " + e.getMessage());
        }
        return out;
    }

    /** How many came since the list was last opened. */
    static int unread(Context c) {
        long seen = new File(c.getFilesDir(), READ).lastModified();
        int n = 0;
        for (Note note : read(c)) if (note.at > seen) n++;
        return n;
    }

    static void markRead(Context c) {
        File f = new File(c.getFilesDir(), READ);
        try {
            if (!f.exists() && !f.createNewFile()) return;
        } catch (IOException e) {
            return;
        }
        //noinspection ResultOfMethodCallIgnored
        f.setLastModified(System.currentTimeMillis());
    }

    /** The latest SHOWN, newest first, as lines: "9:41 PM · Someone's at the door". */
    static String latest(Context c) {
        List<Note> all = read(c);
        StringBuilder s = new StringBuilder();
        java.text.DateFormat day = android.text.format.DateFormat.getMediumDateFormat(c), time = android.text.format.DateFormat.getTimeFormat(c);
        long today = System.currentTimeMillis() / 86_400_000L;
        for (int i = all.size() - 1; i >= 0 && all.size() - i <= SHOWN; i--) {
            Note n = all.get(i);
            java.util.Date d = new java.util.Date(n.at);
            if (s.length() > 0) s.append('\n');
            s.append(n.at / 86_400_000L == today ? time.format(d) : day.format(d)).append(" · ").append(n.text);
        }
        return s.toString();
    }
}

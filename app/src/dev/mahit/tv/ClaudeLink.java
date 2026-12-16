package dev.mahit.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/**
 * Settings › System › Connect Claude (docs/notes/CLAUDE-MCP-PLAN.md §5): which computers may run this TV through MCP, and what
 * they did. Off until someone turns Allow Claude on. A computer pairs with the 6-digit code the page shows (2 minutes,
 * 3 tries) and gets its own 256-bit token, which only the computer keeps (its Keychain): the TV keeps the token's
 * SHA-256, never the token. Each computer is Full Access or Read Only, with the Smart Home and Developer tool sets on
 * or off, and Forget cuts it off at once. Pause (the dynamic dot's Claude activity) holds every call for 10 minutes.
 * The activity is the last 100 actions. Everything lives in files/claude/ in :home, where ToolServer runs. Pure
 * (java.io and org.json), so tools/ClaudeLinkTest runs it on a plain JVM.
 */
final class ClaudeLink {
    /** Broadcast in :home when Allow Claude changes (ToolServer opens or closes with it). */
    static final String ACTION = "dev.mahit.tv.CLAUDE_CHANGED";
    static final long CODE_MS = 120_000, PAUSE_MS = 10 * 60_000L;
    static final int TRIES = 3, ACTIVITY = 100, MAX_COMPUTERS = 8;
    /** How long the dynamic dot shows Claude after its last call. */
    static final long ACTIVE_MS = 60_000;

    static final class Computer {
        String id = "", name = "", hash = "";
        boolean full = true, home = true, developer;
        long paired, lastUsed;
    }

    /** One line of the activity: when, which computer, what (a tool's title and a few words, never a secret). */
    static final class Action {
        final long at;
        final String computer, what;

        Action(long at, String computer, String what) {
            this.at = at;
            this.computer = computer;
            this.what = what;
        }
    }

    private static ClaudeLink shared;

    private final File dir, computersFile, stateFile, activityFile;
    private final SecureRandom random = new SecureRandom();
    private final List<Computer> computers = new ArrayList<>();
    private final List<Action> activity = new ArrayList<>();
    private boolean allowed;
    private long pausedUntil;
    private String tvId = "";
    private String code;
    private long codeUntil;
    private int triesLeft;
    /** The last call (any tier): the dynamic dot shows Claude for ACTIVE_MS after it. */
    volatile long lastCallAt;
    volatile String lastComputer = "", lastWhat = "";

    ClaudeLink(File dir) {
        this.dir = dir;
        computersFile = new File(dir, "computers.json");
        stateFile = new File(dir, "state.json");
        activityFile = new File(dir, "activity.json");
        load();
    }

    /** The one in this process (files/claude). */
    static synchronized ClaudeLink at(File filesDir) {
        if (shared == null) shared = new ClaudeLink(new File(filesDir, "claude"));
        return shared;
    }

    // MARK: - Allow Claude, the TV's id, Pause

    synchronized boolean allowed() {
        return allowed;
    }

    synchronized void setAllowed(boolean on) {
        allowed = on;
        if (!on) code = null;
        saveState();
    }

    /** A random id for this TV, so a computer finds it again when its address changes (Android hides the MAC). */
    synchronized String tvId() {
        if (tvId.isEmpty()) {
            tvId = hex(bytes(8));
            saveState();
        }
        return tvId;
    }

    synchronized long pausedUntil() {
        return pausedUntil;
    }

    synchronized void pause(long now) {
        pausedUntil = now + PAUSE_MS;
        saveState();
    }

    synchronized void resume() {
        pausedUntil = 0;
        saveState();
    }

    /** Whether the dynamic dot shows Claude now: a call in the last minute, or Pause still running. */
    boolean active(long now) {
        return now - lastCallAt < ACTIVE_MS || pausedUntil() > now;
    }

    // MARK: - Pairing

    /** A new code for Pair a Computer (the page shows it). Replaces any earlier one. */
    synchronized String startPairing(long now) {
        code = String.format(java.util.Locale.ROOT, "%06d", random.nextInt(1_000_000));
        codeUntil = now + CODE_MS;
        triesLeft = TRIES;
        return code;
    }

    synchronized String code(long now) {
        return code != null && now < codeUntil ? code : null;
    }

    synchronized void cancelPairing() {
        code = null;
    }

    /**
     * A computer sends the code it was shown: its new token, or null (no code showing, wrong, too late, too many
     * tries: three wrong ones end the code). The name is cut to 40 plain characters.
     */
    synchronized String finishPairing(String typed, String name, long now) {
        if (!allowed || code == null || now >= codeUntil || typed == null) return null;
        if (!MessageDigest.isEqual(code.getBytes(StandardCharsets.UTF_8), typed.trim().getBytes(StandardCharsets.UTF_8))) {
            if (--triesLeft <= 0) code = null;
            return null;
        }
        code = null;
        String token = hex(bytes(32));
        Computer c = new Computer();
        c.id = hex(bytes(4));
        c.name = cleanName(name);
        c.hash = sha256(token);
        c.paired = c.lastUsed = now;
        while (computers.size() >= MAX_COMPUTERS) computers.remove(oldest());
        computers.add(c);
        saveComputers();
        log(now, c.name, "Paired");
        return token;
    }

    /** The computer a token belongs to (and it's used now), or null. Allow Claude off answers null for everyone. */
    synchronized Computer find(String token, long now) {
        if (!allowed || token == null || token.length() != 64) return null;
        String h = sha256(token);
        for (Computer c : computers) {
            if (MessageDigest.isEqual(c.hash.getBytes(StandardCharsets.UTF_8), h.getBytes(StandardCharsets.UTF_8))) {
                if (now - c.lastUsed > 60_000) {   // written at most once a minute
                    c.lastUsed = now;
                    saveComputers();
                }
                return c;
            }
        }
        return null;
    }

    synchronized List<Computer> computers() {
        return new ArrayList<>(computers);
    }

    synchronized void forget(String id) {
        for (int i = computers.size() - 1; i >= 0; i--) if (computers.get(i).id.equals(id)) computers.remove(i);
        saveComputers();
    }

    synchronized void set(String id, String what, boolean on) {
        for (Computer c : computers) {
            if (!c.id.equals(id)) continue;
            if (what.equals("full")) c.full = on;
            else if (what.equals("home")) c.home = on;
            else if (what.equals("developer")) c.developer = on;
        }
        saveComputers();
    }

    /** The MCP caller for a computer: its access, its tool sets, Pause. */
    Mcp.Caller caller(Computer c, long now) {
        Mcp.Caller who = new Mcp.Caller();
        who.computer = c.name;
        who.full = c.full;
        if (c.home) who.sets.add(Mcp.HOME);
        if (c.developer) who.sets.add(Mcp.DEVELOPER);
        who.pausedUntil = pausedUntil();
        if (who.pausedUntil > now) {
            who.pausedText = "until " + new java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(new java.util.Date(who.pausedUntil));
        }
        return who;
    }

    // MARK: - Activity

    synchronized void log(long now, String computer, String what) {
        activity.add(new Action(now, computer, what.length() > 120 ? what.substring(0, 119) + "…" : what));
        while (activity.size() > ACTIVITY) activity.remove(0);
        saveActivity();
    }

    /** Newest first. */
    synchronized List<Action> activity() {
        List<Action> out = new ArrayList<>(activity);
        java.util.Collections.reverse(out);
        return out;
    }

    /** A call came in: the dynamic dot shows it; changes go in the activity too. */
    void called(long now, String computer, String what, boolean changed) {
        lastCallAt = now;
        lastComputer = computer;
        lastWhat = what;
        if (changed) log(now, computer, what);
    }

    // MARK: - Pure helpers

    static String cleanName(String name) {
        String n = name == null ? "" : name.replaceAll("[^\\p{L}\\p{N} ’'._-]", "").trim();
        if (n.length() > 40) n = n.substring(0, 40).trim();
        return n.isEmpty() ? "Computer" : n;
    }

    static String sha256(String s) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format(java.util.Locale.ROOT, "%02x", x));
        return s.toString();
    }

    private byte[] bytes(int n) {
        byte[] b = new byte[n];
        random.nextBytes(b);
        return b;
    }

    private int oldest() {
        int at = 0;
        for (int i = 1; i < computers.size(); i++) if (computers.get(i).lastUsed < computers.get(at).lastUsed) at = i;
        return at;
    }

    // MARK: - Files

    private void load() {
        try {
            JSONObject s = new JSONObject(read(stateFile, "{}"));
            allowed = s.optBoolean("allowed");
            pausedUntil = s.optLong("pausedUntil");
            tvId = s.optString("tvId");
            JSONArray list = new JSONArray(read(computersFile, "[]"));
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null) continue;
                Computer c = new Computer();
                c.id = o.optString("id");
                c.name = o.optString("name");
                c.hash = o.optString("hash");
                c.full = o.optBoolean("full", true);
                c.home = o.optBoolean("home", true);
                c.developer = o.optBoolean("developer");
                c.paired = o.optLong("paired");
                c.lastUsed = o.optLong("lastUsed");
                if (c.hash.length() == 64) computers.add(c);
            }
            JSONArray a = new JSONArray(read(activityFile, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) activity.add(new Action(o.optLong("at"), o.optString("computer"), o.optString("what")));
            }
        } catch (JSONException | RuntimeException e) {
            AppLog.w("Connect Claude: unreadable files, starting again: " + e.getClass().getSimpleName());
        }
    }

    private void saveState() {
        try {
            write(stateFile, new JSONObject().put("allowed", allowed).put("pausedUntil", pausedUntil).put("tvId", tvId).toString());
        } catch (JSONException ignored) {
        }
    }

    private void saveComputers() {
        try {
            JSONArray list = new JSONArray();
            for (Computer c : computers) {
                list.put(new JSONObject().put("id", c.id).put("name", c.name).put("hash", c.hash).put("full", c.full)
                        .put("home", c.home).put("developer", c.developer).put("paired", c.paired).put("lastUsed", c.lastUsed));
            }
            write(computersFile, list.toString());
        } catch (JSONException ignored) {
        }
    }

    private void saveActivity() {
        try {
            JSONArray list = new JSONArray();
            for (Action a : activity) list.put(new JSONObject().put("at", a.at).put("computer", a.computer).put("what", a.what));
            write(activityFile, list.toString());
        } catch (JSONException ignored) {
        }
    }

    private static String read(File f, String fallback) {
        try {
            return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : fallback;
        } catch (IOException e) {
            return fallback;
        }
    }

    private void write(File f, String text) {
        dir.mkdirs();
        File tmp = new File(dir, f.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException e) {
            AppLog.w("Connect Claude: couldn't save " + f.getName());
            return;
        }
        if (!tmp.renameTo(f)) AppLog.w("Connect Claude: couldn't save " + f.getName());
    }
}

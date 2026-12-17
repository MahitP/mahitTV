package dev.mahit.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Claude's MCP on the TV (Mcp, ClaudeLink): both protocol eras, the tiers (read-only computers, Careful tools that
 * ask first, Pause), the tool list's order and hints, and pairing (the code, its tries, tokens kept only as hashes).
 */
public final class McpTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    static final List<String> called = new ArrayList<>();

    static final class Fake implements Mcp.Host {
        final List<Mcp.Tool> tools = new ArrayList<>();

        Fake() {
            tools.add(new Mcp.Tool("tv_status", "TV Status", Mcp.READ, Mcp.EVERYDAY, "The TV now.", Mcp.schema()));
            tools.add(new Mcp.Tool("tv_volume", "Volume", Mcp.ACT, Mcp.EVERYDAY, "Volume.", Mcp.schema("!action:enum=up|down|set:What")));
            tools.add(new Mcp.Tool("tv_screen_off", "Turn the TV Off", Mcp.CAREFUL, Mcp.EVERYDAY, "Standby.", Mcp.schema()));
            tools.add(new Mcp.Tool("tv_lights", "Lights", Mcp.ACT, Mcp.HOME, "Lights.", Mcp.schema()));
            tools.add(new Mcp.Tool("tv_logs", "Logs", Mcp.READ, Mcp.DEVELOPER, "Logs.", Mcp.schema()));
            Mcp.Tool frame = new Mcp.Tool("tv_ui_frame", "Frame", Mcp.READ, Mcp.EVERYDAY, "For the card.", Mcp.schema());
            frame.appOnly = true;
            tools.add(frame);
            tools.get(0).uiResource = "ui://welly/remote";
        }

        @Override public List<Mcp.Tool> tools() { return tools; }

        @Override public JSONObject call(Mcp.Caller who, Mcp.Tool tool, JSONObject args) throws JSONException {
            called.add(tool.name + args.toString());
            return new JSONObject().put("content", new JSONArray().put(Mcp.text("ok"))).put("structuredContent", new JSONObject().put("ok", true));
        }

        @Override public JSONArray resources() throws JSONException {
            return new JSONArray().put(new JSONObject().put("uri", "welly://status").put("name", "status"));
        }

        @Override public JSONArray read(Mcp.Caller who, String uri) throws JSONException {
            return uri.equals("welly://status") ? new JSONArray().put(new JSONObject().put("uri", uri).put("text", "{}")) : null;
        }

        @Override public JSONArray templates() { return new JSONArray(); }

        @Override public JSONArray prompts() { return new JSONArray(); }

        @Override public JSONObject prompt(String name, JSONObject args) { return null; }

        @Override public List<String> complete(String argument, String value) {
            List<String> out = new ArrayList<>();
            for (String k : Arrays.asList("appearance.theme", "appearance.clock_colour", "system.language")) if (k.startsWith(value)) out.add(k);
            return out;
        }

        @Override public String instructions() { return "Find before set."; }

        @Override public String version() { return "9.9"; }

        @Override public String title() { return "Living Room TV"; }
    }

    private static JSONObject rpc(String method, JSONObject params, boolean modern) throws JSONException {
        if (params == null) params = new JSONObject();
        if (modern) {
            params.put("_meta", new JSONObject().put(Mcp.META_VERSION, "2026-07-28")
                    .put(Mcp.META_CLIENT, new JSONObject().put("name", "t").put("version", "1"))
                    .put(Mcp.META_CAPS, new JSONObject()));
        }
        return new JSONObject().put("jsonrpc", "2.0").put("id", 7).put("method", method).put("params", params);
    }

    private static List<String> names(JSONObject answer) {
        List<String> out = new ArrayList<>();
        JSONArray a = answer.optJSONObject("result").optJSONArray("tools");
        for (int i = 0; i < a.length(); i++) out.add(a.optJSONObject(i).optString("name"));
        return out;
    }

    public static void main(String[] args) throws Exception {
        Fake host = new Fake();

        // 2026-07-28: server/discover, versions, every result complete.
        JSONObject d = Mcp.handle(rpc("server/discover", null, true), host, new Mcp.Caller()).optJSONObject("result");
        check("complete".equals(d.optString("resultType")), "discover is complete");
        check(d.optJSONArray("supportedVersions").optString(0).equals("2026-07-28"), "supported versions");
        check(d.optJSONObject("_meta").optJSONObject(Mcp.META_SERVER).optString("title").equals("Living Room TV"), "server info in _meta");
        check(d.optJSONObject("capabilities").has("completions") && "private".equals(d.optString("cacheScope")) && d.optLong("ttlMs") > 0, "capabilities, cache");
        JSONObject old = rpc("tools/list", null, true);
        old.optJSONObject("params").optJSONObject("_meta").put(Mcp.META_VERSION, "1900-01-01");
        JSONObject refused = Mcp.handle(old, host, new Mcp.Caller());
        check(refused.optJSONObject("error").optInt("code") == -32022, "an unknown version");
        check(refused.optJSONObject("error").optJSONObject("data").optString("requested").equals("1900-01-01"), "says what was asked");
        check("400 Bad Request".equals(Mcp.status(refused)), "400 over HTTP");

        // The older kind: initialize, then the same methods without _meta.
        JSONObject init = Mcp.handle(rpc("initialize", new JSONObject().put("protocolVersion", "2025-06-18"), false), host, new Mcp.Caller());
        check("2025-06-18".equals(init.optJSONObject("result").optString("protocolVersion")), "echoes a legacy version");
        check(init.optJSONObject("result").optJSONObject("serverInfo").optString("name").equals("welly"), "serverInfo");
        JSONObject newest = Mcp.handle(rpc("initialize", new JSONObject().put("protocolVersion", "2099-01-01"), false), host, new Mcp.Caller());
        check("2025-11-25".equals(newest.optJSONObject("result").optString("protocolVersion")), "an unknown one: the newest legacy");
        check(Mcp.handle(new JSONObject().put("jsonrpc", "2.0").put("method", "notifications/initialized"), host, new Mcp.Caller()) == null, "notifications get no answer");
        check(Mcp.handle(rpc("ping", null, false), host, new Mcp.Caller()).optJSONObject("result") != null, "ping");
        JSONObject none = Mcp.handle(rpc("sampling/nothing", null, true), host, new Mcp.Caller());
        check(none.optJSONObject("error").optInt("code") == -32601 && "404 Not Found".equals(Mcp.status(none)), "no such method");

        // Which tools a computer sees: its sets, Read only when read-only, the card's only with the card.
        Mcp.Caller full = new Mcp.Caller();
        check(names(Mcp.handle(rpc("tools/list", null, true), host, full)).equals(Arrays.asList("tv_status", "tv_volume", "tv_screen_off")), "everyday, in order");
        full.sets.add(Mcp.HOME);
        full.sets.add(Mcp.DEVELOPER);
        check(names(Mcp.handle(rpc("tools/list", null, true), host, full)).size() == 5, "home and developer sets");
        Mcp.Caller reader = new Mcp.Caller();
        reader.full = false;
        check(names(Mcp.handle(rpc("tools/list", null, true), host, reader)).equals(Arrays.asList("tv_status")), "read-only sees Read tools");
        JSONObject withCard = rpc("tools/list", null, true);
        withCard.optJSONObject("params").optJSONObject("_meta").put(Mcp.META_CAPS, new JSONObject().put(Mcp.UI, new JSONObject()));
        Mcp.Caller desktop = new Mcp.Caller();
        List<String> seen = names(Mcp.handle(withCard, host, desktop));
        check(seen.contains("tv_ui_frame") && desktop.ui, "the card's tools only for a client with MCP Apps");
        JSONObject list = Mcp.handle(rpc("tools/list", null, true), host, desktop).optJSONObject("result");
        JSONObject status = list.optJSONArray("tools").optJSONObject(0), vol = list.optJSONArray("tools").optJSONObject(1);
        JSONObject off = list.optJSONArray("tools").optJSONObject(2);
        check(status.optJSONObject("annotations").optBoolean("readOnlyHint") && !status.optJSONObject("annotations").optBoolean("destructiveHint"), "Read hints");
        check(!vol.optJSONObject("annotations").optBoolean("readOnlyHint"), "Act hints");
        check(off.optJSONObject("annotations").optBoolean("destructiveHint"), "Careful is destructive");
        check(off.optJSONObject("inputSchema").optJSONObject("properties").has("confirmed"), "Careful takes confirmed");
        check("ui://welly/remote".equals(status.optJSONObject("_meta").optJSONObject("ui").optString("resourceUri")), "the card's resource");
        JSONObject frame = list.optJSONArray("tools").optJSONObject(3);
        check("app".equals(frame.optJSONObject("_meta").optJSONObject("ui").optJSONArray("visibility").optString(0)), "app-only visibility");
        check(vol.optJSONObject("inputSchema").optJSONObject("properties").optJSONObject("action").optJSONArray("enum").length() == 3, "enum params");
        check(!host.tools.get(2).input.optJSONObject("properties").has("confirmed"), "the definition itself unchanged");

        // Calls: tiers on the TV.
        called.clear();
        JSONObject ok = Mcp.handle(rpc("tools/call", new JSONObject().put("name", "tv_volume").put("arguments", new JSONObject().put("action", "up")), true), host, full);
        check(!ok.optJSONObject("result").optBoolean("isError") && called.size() == 1, "an Act tool runs");
        check(ok.optJSONObject("result").optJSONObject("structuredContent").optBoolean("ok"), "structured content passes");
        JSONObject ro = Mcp.handle(rpc("tools/call", new JSONObject().put("name", "tv_volume"), true), host, reader);
        check(ro.has("error") && called.size() == 1, "read-only can't even see an Act tool");
        JSONObject ask = Mcp.handle(rpc("tools/call", new JSONObject().put("name", "tv_screen_off"), true), host, full);
        check(ask.optJSONObject("result").optBoolean("isError") && called.size() == 1, "Careful without a yes: refused, says to ask");
        Mcp.handle(rpc("tools/call", new JSONObject().put("name", "tv_screen_off").put("arguments", new JSONObject().put("confirmed", true)), true), host, full);
        check(called.size() == 2, "Careful with confirmed runs");
        JSONObject elicit = rpc("tools/call", new JSONObject().put("name", "tv_screen_off"), true);
        elicit.optJSONObject("params").optJSONObject("_meta").put(Mcp.META_CAPS, new JSONObject().put("elicitation", new JSONObject()));
        Mcp.Caller asker = new Mcp.Caller();
        JSONObject wants = Mcp.handle(elicit, host, asker).optJSONObject("result");
        check("input_required".equals(wants.optString("resultType")) && wants.optJSONObject("inputRequests").has("confirm"), "MRTR asks");
        check(called.size() == 2, "nothing ran while asking");
        JSONObject yes = rpc("tools/call", new JSONObject().put("name", "tv_screen_off").put("requestState", wants.optString("requestState"))
                .put("inputResponses", new JSONObject().put("confirm", new JSONObject().put("action", "accept").put("content", new JSONObject().put("confirm", true)))), true);
        Mcp.handle(yes, host, asker);
        check(called.size() == 3 && called.get(2).contains("confirmed"), "the yes runs it");
        JSONObject no = rpc("tools/call", new JSONObject().put("name", "tv_screen_off")
                .put("inputResponses", new JSONObject().put("confirm", new JSONObject().put("action", "decline"))), true);
        check(Mcp.handle(no, host, asker).optJSONObject("result").optBoolean("isError") && called.size() == 3, "a no doesn't");
        Mcp.Caller paused = new Mcp.Caller();
        paused.pausedUntil = System.currentTimeMillis() + 60_000;
        JSONObject held = Mcp.handle(rpc("tools/call", new JSONObject().put("name", "tv_status"), true), host, paused);
        check(held.optJSONObject("result").optBoolean("isError") && called.size() == 3, "Pause holds everything");
        check(Mcp.handle(rpc("tools/call", new JSONObject().put("name", "tv_nothing"), true), host, full).optJSONObject("error").optInt("code") == -32602, "no such tool");

        // Resources and completion.
        check(Mcp.handle(rpc("resources/read", new JSONObject().put("uri", "welly://status"), true), host, full).optJSONObject("result").optJSONArray("contents").length() == 1, "a resource");
        check(Mcp.handle(rpc("resources/read", new JSONObject().put("uri", "welly://nope"), true), host, full).optJSONObject("error").optInt("code") == -32602, "no such resource");
        JSONObject done = Mcp.handle(rpc("completion/complete", new JSONObject().put("ref", new JSONObject().put("type", "ref/prompt").put("name", "x"))
                .put("argument", new JSONObject().put("name", "key").put("value", "appearance.")), true), host, full).optJSONObject("result");
        check(done.optJSONObject("completion").optJSONArray("values").length() == 2, "completion");

        // Pairing.
        File dir = Files.createTempDirectory("claude").toFile();
        ClaudeLink link = new ClaudeLink(dir);
        long now = 1_000_000;
        String code = link.startPairing(now);
        check(link.finishPairing(code, "Mac", now) == null, "nothing pairs while Allow Claude is off");
        link.setAllowed(true);
        code = link.startPairing(now);
        check(code.matches("\\d{6}"), "six digits");
        String wrong = code.equals("000000") ? "000001" : "000000";
        check(link.finishPairing(wrong, "Mac", now) == null && link.finishPairing(wrong, "Mac", now) == null, "wrong codes");
        String token = link.finishPairing(code, "Robin’s MacBook <script>", now + 1000);
        check(token != null && token.matches("[0-9a-f]{64}"), "a 256-bit token");
        check(link.finishPairing(code, "Again", now) == null, "a code works once");
        ClaudeLink.Computer c = link.find(token, now);
        check(c != null && c.name.equals("Robin’s MacBook script"), "the token finds its computer, the name cleaned");
        check(!new String(Files.readAllBytes(new File(dir, "computers.json").toPath())).contains(token), "the token itself is never kept");
        check(link.find(token.substring(1) + "0", now) == null, "another token");
        code = link.startPairing(now);
        String other = code.equals("111111") ? "222222" : "111111";
        for (int i = 0; i < 3; i++) link.finishPairing(other, "x", now);
        check(link.finishPairing(code, "x", now) == null, "three wrong tries end the code");
        check(link.finishPairing(link.startPairing(now), "late", now + ClaudeLink.CODE_MS) == null, "too late");
        ClaudeLink again = new ClaudeLink(dir);
        check(again.find(token, now) != null && again.allowed(), "kept across restarts");
        Mcp.Caller who = again.caller(again.find(token, now), now);
        check(who.full && who.sets.contains(Mcp.HOME) && !who.sets.contains(Mcp.DEVELOPER), "a new computer: full, home, no developer");
        again.set(c.id, "full", false);
        check(!again.caller(again.find(token, now), now).full, "read-only");
        again.pause(now);
        check(again.caller(again.find(token, now), now).pausedUntil == now + ClaudeLink.PAUSE_MS && again.active(now + 1), "Pause");
        again.setAllowed(false);
        check(again.find(token, now) == null, "Allow Claude off cuts everyone off");
        again.setAllowed(true);
        again.forget(c.id);
        check(again.find(token, now) == null, "Forget");
        check(again.activity().get(0).what.equals("Paired"), "the activity");
        check(ClaudeLink.cleanName("").equals("Computer") && ClaudeLink.cleanName("abcdefghijklmnopqrstuvwxyzabcdefghijklmnopqrstuvwxyz").length() == 40, "names");
        check(ClaudeLink.cleanName("").equals("Computer"), "names");

        // Streamable HTTP's headers must agree with the body.
        JSONObject body = rpc("tools/call", new JSONObject().put("name", "tv_volume"), true);
        check(ToolServer.headerProblem("POST /mcp HTTP/1.1\r\nHost: x\r\n", body) == null, "no headers: an older client");
        check(ToolServer.headerProblem("POST /mcp HTTP/1.1\r\nMcp-protocol-version: 2026-07-28\r\nMcp-Method: tools/call\r\nMcp-Name: tv_volume\r\n", body) == null, "matching headers");
        check(ToolServer.headerProblem("POST /mcp HTTP/1.1\r\nMCP-Protocol-Version: 2025-06-18\r\n", body) != null, "another version");
        check(ToolServer.headerProblem("POST /mcp HTTP/1.1\r\nMcp-Method: tools/list\r\n", body) != null, "another method");
        check(ToolServer.headerProblem("POST /mcp HTTP/1.1\r\nMcp-Name: tv_screen_off\r\n", body) != null, "another tool");
        check(Discovery.answer("ab12", "Living Room", 7080).contains("\"port\":7080"), "discovery's answer");
        check(Mcp.error(null, -32020, "x").has("id"), "an error for no id still says id: null");

        // Finding a setting from what people call it (the words the remote's titles aren't needed for).
        String[][] golden = {
                {"dark mode", "appearance.theme"}, {"clock colour", "appearance.clock_colour"}, {"clock color", "appearance.clock_colour"},
                {"24 hour clock", "appearance.clock"}, {"bigger text", "appearance.text_size"}, {"font size", "appearance.text_size"},
                {"screensaver", "screensaver.type"}, {"screen saver look", "screensaver.type"}, {"sleepy welly", "screensaver.type"},
                {"lyrics on the screensaver", "screensaver.lyrics"}, {"rain soon", "widgets.rain"}, {"air quality", "widgets.air_quality"},
                {"aqi", "widgets.air_quality"}, {"bin night", "widgets.bin_night"}, {"trash day", "widgets.bin_night"},
                {"moon phase", "widgets.moon"}, {"world clock", "widgets.world_clock_1"}, {"headlines", "widgets.headlines"},
                {"nfl scores", "widgets.scores"}, {"show widgets", "widgets.show"}, {"christmas lights", "ambience.fairy_lights"},
                {"music glow", "music_glow.on"}, {"ambilight", "music_glow.on"}, {"startup sound", "startup.intro"},
                {"click sounds", "startup.sounds"}, {"reduce motion", "startup.reduce_motion"}, {"night shift", "startup.bedtime_tint"},
                {"fahrenheit", "location.temperature"}, {"celsius", "location.temperature"}, {"now playing", "now.now_playing"},
                {"bitcoin", "now.bitcoin"}, {"top shelf", "picks.top_shelf"}, {"language", "system.language"},
                {"spanish", "system.language"}, {"performance", "system.performance"}, {"usb debugging", "system.keep_debugging"},
                {"tv name", "about.name"}, {"ip address", "about.ip_address"}, {"wifi", "tv.network"}, {"bluetooth headphones", "tv.remotes"},
                {"sleep timer", "remote.sleep_timer"}, {"anime", "picks.cartoons"}, {"weather effects", "ambience.weather_effects"},
        };
        int hits = 0;
        StringBuilder misses = new StringBuilder();
        for (String[] g : golden) {
            String q = SettingsActivity.SettingsView.Catalog.norm(g[0]);
            SettingsActivity.SettingsView.Catalog.Entry best = null;
            int top = 0;
            for (SettingsActivity.SettingsView.Catalog.Entry x : SettingsActivity.SettingsView.Catalog.ALL) {
                int sc = SettingsActivity.SettingsView.Catalog.score(q, SettingsActivity.SettingsView.Catalog.norm(x.key.replace('.', ' ').replace('_', ' ')),
                        "", SettingsActivity.SettingsView.Catalog.norm(x.words), "", true);
                if (sc > top) {
                    top = sc;
                    best = x;
                }
            }
            if (best != null && best.key.equals(g[1])) hits++;
            else misses.append(" ").append(g[0]).append("→").append(best == null ? "nothing" : best.key);
        }
        check(hits >= golden.length * 95 / 100, "find: " + hits + "/" + golden.length + ", missed" + misses);
        check(SettingsActivity.SettingsView.Catalog.word("colr", "clock color") == 0 && SettingsActivity.SettingsView.Catalog.word("colour", "color") == 3,
                "one letter off only for longer words");
        check(SettingsActivity.SettingsView.Catalog.score("bin night card", "widgets bin night", "", "trash day", "", true) == 0
                && SettingsActivity.SettingsView.Catalog.score("bin night card", "widgets bin night", "", "trash day", "", false)
                > SettingsActivity.SettingsView.Catalog.score("bin night card", "widgets your cards", "card", "card", "", false),
                "nearest: the row with most of the words wins, only when not every word is needed");
        // On "Who's Watching?" nobody's settings change; what only looks, or runs the TV, still works.
        JSONObject bare = new JSONObject();
        check(McpTools.someones("tv_set_setting", bare) && McpTools.someones("tv_undo", bare) && McpTools.someones("tv_show_setting", bare)
                && McpTools.someones("tv_dock", new JSONObject().put("action", "add")) && !McpTools.someones("tv_dock", new JSONObject().put("action", "get"))
                && !McpTools.someones("tv_get_setting", bare) && !McpTools.someones("tv_volume", bare) && !McpTools.someones("tv_lock", bare), "locked: no settings");
        check(McpTools.someones("tv_continue_here", bare), "locked: nobody's show carried on");
        System.out.println("McpTest: " + checks + " checks passed (find " + hits + "/" + golden.length + (misses.length() > 0 ? ", missed" + misses : "") + ")");
    }
}

package dev.mahit.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The Model Context Protocol, for Claude on a computer (docs/notes/CLAUDE-MCP-PLAN.md): one JSON-RPC request in, its answer out.
 * Speaks MCP 2026-07-28 (stateless: server/discover, the version in each request's _meta) and the older kind that
 * starts with initialize (2025-03-26 to 2025-11-25) on the same endpoint, "dual-era". The safety tiers are enforced
 * here, on the TV, whatever the client says: a read-only computer only sees and runs Read tools, a Careful tool runs
 * only once the person said yes (MCP elicitation, or confirmed: true after Claude asked them), and nothing runs while
 * the TV has Claude paused. Pure (org.json only), so tools/McpTest runs it on a plain JVM; the TV's side is McpTools.
 */
final class Mcp {
    static final String VERSION = "2026-07-28";
    static final String[] LEGACY = {"2025-11-25", "2025-06-18", "2025-03-26"};
    static final String META_VERSION = "io.modelcontextprotocol/protocolVersion",
            META_CAPS = "io.modelcontextprotocol/clientCapabilities", META_CLIENT = "io.modelcontextprotocol/clientInfo",
            META_SERVER = "io.modelcontextprotocol/serverInfo", UI = "io.modelcontextprotocol/ui";
    static final String UI_MIME = "text/html;profile=mcp-app";
    /** Tiers (D6): Read changes nothing; Act changes something, with Undo where it can; Careful asks first. */
    static final int READ = 0, ACT = 1, CAREFUL = 2;
    static final int UNSUPPORTED = -32022, NO_METHOD = -32601, BAD_PARAMS = -32602, INTERNAL = -32603;
    /** The tool sets a computer can have (Connect Claude): everyday is always on. */
    static final String EVERYDAY = "everyday", HOME = "home", DEVELOPER = "developer";

    static final class Tool {
        final String name, title, description, set;
        final int tier;
        final JSONObject input;
        JSONObject output;      // outputSchema, when the answer is structured
        boolean openWorld;      // it reaches the internet (TMDB, the weather)
        boolean appOnly;        // only the TV Remote card calls it (_meta.ui.visibility ["app"])
        String uiResource;      // the card it shows in Claude Desktop (_meta.ui.resourceUri)
        String icon;            // a data: URI (PNG, 64 px)

        Tool(String name, String title, int tier, String set, String description, JSONObject input) {
            this.name = name;
            this.title = title;
            this.tier = tier;
            this.set = set;
            this.description = description;
            this.input = input;
        }
    }

    /** Who's asking: a paired computer, as ClaudeLink knows it, and what its client can do. */
    static final class Caller {
        String computer = "";
        String person = "";     // Welly's own calls: the profile, so each one undoes only its own settings
        boolean full = true;
        final Set<String> sets = new HashSet<>();
        long pausedUntil;       // System.currentTimeMillis() until which the TV answers "paused"
        String pausedText = ""; // what to say then ("until 9:41 PM")
        boolean ui, elicitation;

        Caller() {
            sets.add(EVERYDAY);
        }
    }

    interface Host {
        /** Every tool, in a fixed order (the spec wants a deterministic list). */
        List<Tool> tools();

        /** One call: a CallToolResult's fields (content, structuredContent, isError). Off the UI thread. */
        JSONObject call(Caller who, Tool tool, JSONObject args) throws JSONException;

        JSONArray resources() throws JSONException;

        /** resources/read's contents array, or null when there's no such resource. */
        JSONArray read(Caller who, String uri) throws JSONException;

        JSONArray templates() throws JSONException;

        JSONArray prompts() throws JSONException;

        /** prompts/get's result (description, messages), or null when there's no such prompt. */
        JSONObject prompt(String name, JSONObject args) throws JSONException;

        /** Up to 100 completions for an argument (a setting's key, an app, a profile). */
        List<String> complete(String argument, String value);

        String instructions();

        String version();

        /** The TV's name for this server (About This TV's name), shown in the client. */
        String title();
    }

    private Mcp() {}

    /** The answer to one request, or null for a notification (no id). Never throws. */
    static JSONObject handle(JSONObject req, Host host, Caller who) {
        Object id = req.opt("id");
        String method = req.optString("method");
        JSONObject params = req.optJSONObject("params");
        if (params == null) params = new JSONObject();
        JSONObject meta = params.optJSONObject("_meta");
        JSONObject caps = meta == null ? null : meta.optJSONObject(META_CAPS);
        if (caps != null) {
            who.ui = who.ui || caps.has(UI) || (caps.optJSONObject("extensions") != null && caps.optJSONObject("extensions").has(UI));
            who.elicitation = who.elicitation || caps.has("elicitation");
        }
        if (id == null || id == JSONObject.NULL) return null;
        try {
            String asked = meta == null ? null : meta.optString(META_VERSION, null);
            if (asked != null && !VERSION.equals(asked)) {
                JSONArray supported = new JSONArray().put(VERSION);
                for (String v : LEGACY) supported.put(v);
                return error(id, UNSUPPORTED, "Unsupported protocol version",
                        new JSONObject().put("supported", supported).put("requested", asked));
            }
            JSONObject result;
            switch (method) {
                case "server/discover":
                    result = new JSONObject().put("supportedVersions", new JSONArray().put(VERSION))
                            .put("capabilities", capabilities())
                            .put("_meta", new JSONObject().put(META_SERVER, serverInfo(host)))
                            .put("instructions", host.instructions());
                    cache(result, 3_600_000);
                    break;
                case "initialize": {
                    String want = params.optString("protocolVersion");
                    String chosen = LEGACY[0];
                    for (String v : LEGACY) if (v.equals(want)) chosen = v;
                    JSONObject c = params.optJSONObject("capabilities");
                    if (c != null) {
                        who.ui = who.ui || c.has(UI) || (c.optJSONObject("extensions") != null && c.optJSONObject("extensions").has(UI));
                        who.elicitation = who.elicitation || c.has("elicitation");
                    }
                    result = new JSONObject().put("protocolVersion", chosen).put("capabilities", capabilities())
                            .put("serverInfo", serverInfo(host)).put("instructions", host.instructions());
                    break;
                }
                case "ping":
                case "logging/setLevel":
                    result = new JSONObject();
                    break;
                case "tools/list": {
                    JSONArray list = new JSONArray();
                    for (Tool t : visible(host.tools(), who)) list.put(describe(t));
                    result = new JSONObject().put("tools", list);
                    cache(result, 60_000);
                    break;
                }
                case "tools/call":
                    result = call(host, who, params);
                    if (result.has("error")) return error(id, result.optInt("error"), result.optString("message"), null);
                    break;
                case "resources/list":
                    result = new JSONObject().put("resources", host.resources());
                    cache(result, 60_000);
                    break;
                case "resources/templates/list":
                    result = new JSONObject().put("resourceTemplates", host.templates());
                    cache(result, 3_600_000);
                    break;
                case "resources/read": {
                    JSONArray contents = host.read(who, params.optString("uri"));
                    if (contents == null) return error(id, BAD_PARAMS, "No such resource: " + params.optString("uri"), null);
                    result = new JSONObject().put("contents", contents);
                    cache(result, 5_000);
                    break;
                }
                case "prompts/list":
                    result = new JSONObject().put("prompts", host.prompts());
                    cache(result, 3_600_000);
                    break;
                case "prompts/get": {
                    JSONObject args = params.optJSONObject("arguments");
                    result = host.prompt(params.optString("name"), args == null ? new JSONObject() : args);
                    if (result == null) return error(id, BAD_PARAMS, "No such prompt: " + params.optString("name"), null);
                    break;
                }
                case "completion/complete": {
                    JSONObject arg = params.optJSONObject("argument");
                    List<String> all = arg == null ? Collections.<String>emptyList()
                            : host.complete(arg.optString("name"), arg.optString("value"));
                    JSONArray values = new JSONArray();
                    for (int i = 0; i < all.size() && i < 100; i++) values.put(all.get(i));
                    result = new JSONObject().put("completion", new JSONObject().put("values", values)
                            .put("total", all.size()).put("hasMore", all.size() > 100));
                    break;
                }
                default:
                    return error(id, NO_METHOD, "No method " + method, null);
            }
            if (!result.has("resultType")) result.put("resultType", "complete");
            return new JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result);
        } catch (JSONException | RuntimeException e) {
            try {
                return error(id, INTERNAL, "The TV couldn't answer that", null);
            } catch (JSONException impossible) {
                return null;
            }
        }
    }

    private static JSONObject call(Host host, Caller who, JSONObject params) throws JSONException {
        String name = params.optString("name");
        Tool tool = null;
        for (Tool t : host.tools()) if (t.name.equals(name) && shows(t, who)) tool = t;
        if (tool == null) return new JSONObject().put("error", BAD_PARAMS).put("message", "No tool " + name);
        JSONObject args = params.optJSONObject("arguments");
        if (args == null) args = new JSONObject();
        long now = System.currentTimeMillis();
        if (who.pausedUntil > now) {
            return failure("Claude is paused on the TV " + who.pausedText + ". Someone at the TV paused it from the "
                    + "dynamic dot: wait, or ask them to resume it there.");
        }
        if (tool.tier > READ && !who.full) {
            return failure("This computer can only look, not change anything (Settings › System › Connect Claude on "
                    + "the TV gives it full access).");
        }
        if (tool.tier == CAREFUL && !args.optBoolean("confirmed")) {
            JSONObject answers = params.optJSONObject("inputResponses");
            JSONObject yes = answers == null ? null : answers.optJSONObject("confirm");
            boolean accepted = yes != null && "accept".equals(yes.optString("action"))
                    && (yes.optJSONObject("content") == null || yes.optJSONObject("content").optBoolean("confirm", true));
            if (yes != null && !accepted) return failure("The person said no, so nothing changed.");
            if (!accepted) {
                if (who.elicitation) return confirm(tool, args);
                return failure("This changes something people at the TV will notice (" + tool.title + "). Ask the "
                        + "person first, then call it again with confirmed: true.");
            }
            args.put("confirmed", true);
        }
        JSONObject r = host.call(who, tool, args);
        if (!r.has("content")) r.put("content", new JSONArray());
        if (!r.has("isError")) r.put("isError", false);
        return r;
    }

    /** MRTR (2026-07-28): an elicitation the client shows the person; it calls again with their answer. */
    private static JSONObject confirm(Tool tool, JSONObject args) throws JSONException {
        JSONObject schema = new JSONObject().put("type", "object").put("properties", new JSONObject().put("confirm",
                new JSONObject().put("type", "boolean").put("title", tool.title).put("default", true)))
                .put("required", new JSONArray().put("confirm"));
        JSONObject ask = new JSONObject().put("method", "elicitation/create").put("params", new JSONObject()
                .put("mode", "form").put("message", tool.title + " on the TV?").put("requestedSchema", schema));
        return new JSONObject().put("resultType", "input_required").put("inputRequests", new JSONObject().put("confirm", ask))
                .put("requestState", tool.name);
    }

    static JSONObject failure(String text) throws JSONException {
        return new JSONObject().put("content", new JSONArray().put(text(text))).put("isError", true);
    }

    static JSONObject text(String text) throws JSONException {
        return new JSONObject().put("type", "text").put("text", text);
    }

    /** The tools this caller sees, in the host's order: its sets, Read only if it's read-only, the card's if it has one. */
    static List<Tool> visible(List<Tool> all, Caller who) {
        List<Tool> out = new ArrayList<>();
        for (Tool t : all) if (shows(t, who)) out.add(t);
        return out;
    }

    private static boolean shows(Tool t, Caller who) {
        if (t.appOnly) return who.ui && (who.full || t.tier == READ);
        return who.sets.contains(t.set) && (who.full || t.tier == READ);
    }

    /** A tool as tools/list gives it: its title and hints from its tier, and `confirmed` on a Careful one. */
    static JSONObject describe(Tool t) throws JSONException {
        JSONObject input = new JSONObject(t.input.toString());
        if (t.tier == CAREFUL) {
            JSONObject props = input.optJSONObject("properties");
            if (props == null) input.put("properties", props = new JSONObject());
            props.put("confirmed", new JSONObject().put("type", "boolean")
                    .put("description", "true once the person said yes to this"));
        }
        JSONObject hints = new JSONObject().put("title", t.title).put("readOnlyHint", t.tier == READ)
                .put("destructiveHint", t.tier == CAREFUL).put("idempotentHint", t.tier == READ)
                .put("openWorldHint", t.openWorld);
        JSONObject o = new JSONObject().put("name", t.name).put("title", t.title).put("description", t.description)
                .put("inputSchema", input).put("annotations", hints);
        if (t.output != null) o.put("outputSchema", t.output);
        if (t.icon != null) {
            o.put("icons", new JSONArray().put(new JSONObject().put("src", t.icon).put("mimeType", "image/png")
                    .put("sizes", new JSONArray().put("64x64"))));
        }
        if (t.appOnly || t.uiResource != null) {
            JSONObject ui = new JSONObject();
            if (t.uiResource != null) ui.put("resourceUri", t.uiResource);
            ui.put("visibility", t.appOnly ? new JSONArray().put("app") : new JSONArray().put("model").put("app"));
            o.put("_meta", new JSONObject().put("ui", ui));
        }
        return o;
    }

    private static JSONObject capabilities() throws JSONException {
        return new JSONObject().put("tools", new JSONObject()).put("resources", new JSONObject())
                .put("prompts", new JSONObject()).put("completions", new JSONObject());
    }

    private static JSONObject serverInfo(Host host) throws JSONException {
        return new JSONObject().put("name", "welly").put("title", host.title()).put("version", host.version());
    }

    private static void cache(JSONObject result, long ttlMs) throws JSONException {
        result.put("ttlMs", ttlMs).put("cacheScope", "private");   // the TV's own answers: never for a shared cache
    }

    private static JSONObject error(Object id, int code, String message, JSONObject data) throws JSONException {
        JSONObject e = new JSONObject().put("code", code).put("message", message);
        if (data != null) e.put("data", data);
        return new JSONObject().put("jsonrpc", "2.0").put("id", id).put("error", e);
    }

    /** A JSON-RPC error answer, for the transport (ToolServer): never throws. */
    static JSONObject error(Object id, int code, String message) {
        try {
            return error(id == null ? JSONObject.NULL : id, code, message, null);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    /** The HTTP status for an answer (Streamable HTTP): 400 for a version it can't speak, 404 for no such method. */
    static String status(JSONObject answer) {
        JSONObject e = answer == null ? null : answer.optJSONObject("error");
        if (e == null) return "200 OK";
        int code = e.optInt("code");
        return code == UNSUPPORTED ? "400 Bad Request" : code == NO_METHOD ? "404 Not Found" : "200 OK";
    }

    /** A JSON Schema object from "name:type:description" params, "!" first for a required one (as WellyTools'). */
    static JSONObject schema(String... params) {
        try {
            JSONObject props = new JSONObject();
            JSONArray required = new JSONArray();
            for (String p : params) {
                String[] s = p.split(":", 3);
                String n = s[0];
                if (n.startsWith("!")) {
                    n = n.substring(1);
                    required.put(n);
                }
                JSONObject prop = new JSONObject().put("description", s[2]);
                if (s[1].startsWith("enum=")) {
                    JSONArray values = new JSONArray();
                    for (String v : s[1].substring(5).split("\\|")) values.put(v);
                    prop.put("type", "string").put("enum", values);
                } else if (s[1].equals("array")) {
                    prop.put("type", "array").put("items", new JSONObject().put("type", "string"));
                } else {
                    prop.put("type", s[1]);
                }
                props.put(n, prop);
            }
            JSONObject o = new JSONObject().put("type", "object").put("properties", props);
            if (required.length() > 0) o.put("required", required);
            return o;
        } catch (JSONException e) {
            throw new IllegalArgumentException(e);
        }
    }
}

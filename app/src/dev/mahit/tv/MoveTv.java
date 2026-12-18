package dev.mahit.tv;

import java.util.List;
import java.util.Locale;

/**
 * Move to another TV (couch-tv #10): pause here, carry on there. The other TVs are the home's (`TvHome.members()`,
 * paired in Settings › System › Other TVs); what plays goes to one as a sealed `play_here` (`Handoff.send`). Only private IPv4
 * addresses written as numbers: nothing is looked up, nothing leaves the home network.
 */
final class MoveTv {
    private MoveTv() {}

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
    static TvHome.Member pick(List<TvHome.Member> all, String said) {
        String want = said == null ? "" : said.trim().toLowerCase(Locale.ROOT).replaceFirst("^the ", "");
        if (want.isEmpty()) return all.size() == 1 ? all.get(0) : null;
        for (TvHome.Member t : all) if (t.name.toLowerCase(Locale.ROOT).equals(want)) return t;
        for (TvHome.Member t : all) {
            String n = t.name.toLowerCase(Locale.ROOT);
            if (!n.isEmpty() && (n.contains(want) || want.contains(n))) return t;
        }
        return null;
    }

    /**
     * The intent a Watch Next entry resumes with, only into `pkg` (an `intent:` URI naming another app is refused).
     * `fromAnotherTv`: the link came from another TV, so its flags and extras are dropped (only the address and action
     * stay); this TV's own Watch Next keeps them.
     */
    static android.content.Intent resume(String uri, String pkg, boolean fromAnotherTv) {
        if (uri == null || uri.isEmpty()) return null;
        try {
            android.content.Intent i = uri.startsWith("intent:")
                    ? android.content.Intent.parseUri(uri, android.content.Intent.URI_INTENT_SCHEME)
                    : new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(uri));
            if (i.getPackage() != null && !i.getPackage().equals(pkg)) return null;
            if (i.getComponent() != null && !i.getComponent().getPackageName().equals(pkg)) return null;
            i.setSelector(null);
            i.setPackage(pkg);
            int flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK;
            if (!fromAnotherTv) return i.addFlags(flags);
            i.replaceExtras((android.os.Bundle) null);
            return i.setFlags(flags);
        } catch (java.net.URISyntaxException | RuntimeException e) {
            return null;
        }
    }
}

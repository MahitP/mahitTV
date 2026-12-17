package dev.mahit.tv;

import org.json.JSONObject;

/** Seal: sealed messages between TVs: round trip, tampering, wrong key, clock, replay, and the vector the web copy must match. */
public final class SealTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static byte[] fill(int n, int b) {
        byte[] a = new byte[n];
        java.util.Arrays.fill(a, (byte) b);
        return a;
    }

    public static void main(String[] args) throws Exception {
        byte[] key = fill(32, 0x11);
        long now = 1_700_000_000_000L;
        JSONObject body = new JSONObject().put("kind", "places");

        String box = Seal.seal(key, "tv1", now, body);
        Seal.Opened ok = Seal.open(key, box, now, new Seal.Seen());
        check(ok.status == Seal.OK && ok.body.getString("kind").equals("places") && ok.body.getString("from").equals("tv1")
                && ok.body.getLong("at") == now, "roundTrip");

        char[] bad = box.toCharArray();
        bad[40] = bad[40] == '0' ? '1' : '0';
        check(Seal.open(key, new String(bad), now, new Seal.Seen()).status == Seal.BAD, "tamperedRefused");
        check(Seal.open(key, "", now, new Seal.Seen()).status == Seal.BAD && Seal.open(key, "zz", now, new Seal.Seen()).status == Seal.BAD
                && Seal.open(key, null, now, new Seal.Seen()).status == Seal.BAD, "junk is BAD, never a crash");
        check(Seal.open(fill(32, 0x12), box, now, new Seal.Seen()).status == Seal.BAD, "wrongKeyRefused");

        check(Seal.open(key, Seal.seal(key, "tv1", now - 121_000, body), now, new Seal.Seen()).status == Seal.CLOCK, "staleRefusedAsClock (past)");
        check(Seal.open(key, Seal.seal(key, "tv1", now + 121_000, body), now, new Seal.Seen()).status == Seal.CLOCK, "staleRefusedAsClock (future)");
        check(Seal.open(key, Seal.seal(key, "tv1", now - 120_000, body), now, new Seal.Seen()).status == Seal.OK, "two minutes exactly is fine");

        Seal.Seen seen = new Seal.Seen();
        check(Seal.open(key, box, now, seen).status == Seal.OK, "first time");
        check(Seal.open(key, box, now, seen).status == Seal.REPLAY, "replayRefused");
        check(Seal.open(key, box, now + 60_000, seen).status == Seal.REPLAY, "still remembered a minute later");
        Seal.Seen later = new Seal.Seen();
        byte[] n = fill(12, 7);
        check(later.fresh(n, now) && !later.fresh(n, now + 299_000) && later.fresh(n, now + 300_001 + 299_000 + 2), "forgotten after 5 minutes");
        Seal.Seen many = new Seal.Seen();
        for (int i = 0; i < 2500; i++) many.fresh(new byte[] {(byte) i, (byte) (i >> 8), 1, 2, 3, 4, 5, 6, 7, 8, 9, 10}, now);
        check(many.size() <= 2000, "memory is capped");

        check(Seal.hex(Seal.hex("00ff10")).equals("00ff10") && Seal.hex("0g") == null && Seal.hex("abc") == null, "hex");

        String vector = Seal.seal(key, "tv1", 1_700_000_000_000L, body, fill(12, 0x22));
        check(vector.equals("012222222222222222222222226cd56c20aeabbd65c74fb25d2bc39af733b1ab9005ec8e71703b7cd92bcd4762315d91336498c9ee7e68dd1dd6687905ce4fdfb2b1ddc5793a35c3807a84d64139"), "vector"); // plaintext {"kind":"places","from":"tv1","at":1700000000000}
        System.out.println("SealTest: " + checks + " checks passed");
    }
}

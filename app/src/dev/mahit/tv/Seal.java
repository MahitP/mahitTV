package dev.mahit.tv;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONObject;

/**
 * Sealed messages between the TVs of one home: 0x01 | nonce(12) | AES-256-GCM(key, nonce, json, aad), as lowercase hex.
 * The json carries "from" (sender TV id) and "at" (ms). The web app has an ES5 copy that must match the test vector.
 */
final class Seal {
    static final int OK = 0, BAD = 1, CLOCK = 2, REPLAY = 3;
    private static final byte[] AAD = "welly-handoff-1".getBytes(StandardCharsets.UTF_8);
    private static final long SKEW_MS = 120_000, MEMORY_MS = 300_000;
    private static final int MEMORY_MAX = 2000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private Seal() {}

    static final class Opened {
        final int status;
        final JSONObject body; // only when status is OK
        Opened(int status, JSONObject body) { this.status = status; this.body = body; }
    }

    /** Nonces seen lately: a copy of a box is refused. */
    static final class Seen {
        private final LinkedHashMap<String, Long> nonces = new LinkedHashMap<>();

        synchronized boolean fresh(byte[] nonce, long now) {
            for (Iterator<Long> it = nonces.values().iterator(); it.hasNext(); ) {
                if (now - it.next() <= MEMORY_MS) break; // oldest first, so the rest are newer
                it.remove();
            }
            String id = hex(nonce);
            if (nonces.containsKey(id)) return false;
            if (nonces.size() >= MEMORY_MAX) {
                Iterator<Map.Entry<String, Long>> it = nonces.entrySet().iterator();
                it.next();
                it.remove();
            }
            nonces.put(id, now);
            return true;
        }

        synchronized int size() { return nonces.size(); }
    }

    static String seal(byte[] key, String from, long now, JSONObject body) {
        byte[] nonce = new byte[12];
        RANDOM.nextBytes(nonce);
        return seal(key, from, now, body, nonce);
    }

    /** With a chosen nonce: tests and vectors only. */
    static String seal(byte[] key, String from, long now, JSONObject body, byte[] nonce) {
        if (key == null || key.length != 32) throw new IllegalArgumentException("key must be 32 bytes");
        try {
            JSONObject plain = new JSONObject(body.toString()); // a copy: the caller's body stays as it was
            plain.put("from", from).put("at", now);
            byte[] box = new byte[13];
            box[0] = 1;
            System.arraycopy(nonce, 0, box, 1, 12);
            byte[] enc = cipher(Cipher.ENCRYPT_MODE, key, nonce).doFinal(plain.toString().getBytes(StandardCharsets.UTF_8));
            byte[] all = new byte[13 + enc.length];
            System.arraycopy(box, 0, all, 0, 13);
            System.arraycopy(enc, 0, all, 13, enc.length);
            return hex(all);
        } catch (Exception e) {
            throw new IllegalArgumentException("seal failed", e);
        }
    }

    static Opened open(byte[] key, String hex, long now, Seen seen) {
        byte[] box = hex(hex);
        if (key == null || key.length != 32 || box == null || box.length < 13 + 16 || box[0] != 1) return new Opened(BAD, null);
        byte[] nonce = new byte[12];
        System.arraycopy(box, 1, nonce, 0, 12);
        JSONObject body;
        try {
            byte[] plain = cipher(Cipher.DECRYPT_MODE, key, nonce).doFinal(box, 13, box.length - 13);
            body = new JSONObject(new String(plain, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return new Opened(BAD, null); // bad tag, wrong key, or not json
        }
        if (!body.has("at") || !body.has("from")) return new Opened(BAD, null);
        if (Math.abs(now - body.optLong("at")) > SKEW_MS) return new Opened(CLOCK, null);
        if (!seen.fresh(nonce, now)) return new Opened(REPLAY, null);
        return new Opened(OK, body);
    }

    private static Cipher cipher(int mode, byte[] key, byte[] nonce) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        c.updateAAD(AAD);
        return c;
    }

    static String hex(byte[] b) {
        char[] out = new char[b.length * 2];
        for (int i = 0; i < b.length; i++) {
            out[i * 2] = Character.forDigit((b[i] >> 4) & 15, 16);
            out[i * 2 + 1] = Character.forDigit(b[i] & 15, 16);
        }
        return new String(out);
    }

    /** Null when it is not an even run of hex digits. */
    static byte[] hex(String s) {
        if (s == null || s.length() % 2 != 0) return null;
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            int hi = nibble(s.charAt(i * 2)), lo = nibble(s.charAt(i * 2 + 1));
            if (hi < 0 || lo < 0) return null;
            b[i] = (byte) (hi * 16 + lo);
        }
        return b;
    }

    private static int nibble(char c) { // ASCII only: Character.digit also takes other scripts' digits
        return c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 'a' + 10 : c >= 'A' && c <= 'F' ? c - 'A' + 10 : -1;
    }
}

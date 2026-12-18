package dev.mahit.tv;

import java.math.BigInteger;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * SPAKE2 over RFC 3526 group 14: two TVs agree on a session key from a short code,
 * and a wrong guess at the code learns nothing. The web copy must match byte for byte.
 */
final class Spake2 {
    static final String P_HEX =
        "FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD129024E088A67CC74020BBEA63B139B22514A08798E3404DD"
        + "EF9519B3CD3A431B302B0A6DF25F14374FE1356D6D51C245E485B576625E7EC6F44C42E9A637ED6B0BFF5CB6F406B7ED"
        + "EE386BFB5A899FA5AE9F24117C4B1FE649286651ECE45B3DC2007CB8A163BF0598DA48361C55D39A69163FA8FD24CF5F"
        + "83655D23DCA3AD961C62F356208552BB9ED529077096966D670C354E4ABC9804F1746C08CA18217C32905E462E36CE3B"
        + "E39E772C180E86039B2783A2EC07A28FB5C55DF06F4C52C9DE2BCBF6955817183995497CEA956AE515D2261898FA0510"
        + "15728E5A8AACAA68FFFFFFFFFFFFFFFF";

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final BigInteger P = new BigInteger(1, Seal.hex(P_HEX));
    private static final BigInteger Q = P.shiftRight(1);
    private static final BigInteger G = BigInteger.valueOf(2);
    private static final BigInteger M = h2g("welly M");
    private static final BigInteger N = h2g("welly N");

    private final boolean joiner;
    private final byte[] w;
    private final BigInteger wInt;
    private final BigInteger secret;
    private final BigInteger mine;
    private final byte[] idJ, idH;
    private byte[] tt;
    private boolean received;

    Spake2(boolean joiner, String code, String idJ, String idH) {
        this(joiner, code, idJ, idH, randomSecret());
    }

    /** For vectors: the secret is fixed. */
    Spake2(boolean joiner, String code, String idJ, String idH, BigInteger fixedSecret) {
        this.joiner = joiner;
        this.idJ = idJ.getBytes(UTF8);
        this.idH = idH.getBytes(UTF8);
        wInt = wOf(code);
        w = minimal(wInt);
        secret = fixedSecret;
        mine = G.modPow(secret, P).multiply(blind(joiner).modPow(wInt, P)).mod(P);
    }

    byte[] message() {
        return fixed(mine);
    }

    /** False when theirs is not a group element, or the exchange is degenerate; then the pairing is over. */
    boolean receive(byte[] theirs) {
        if (received) throw new IllegalStateException("one exchange per object");
        received = true;
        if (theirs == null || theirs.length == 0 || theirs.length > 256) return false;
        BigInteger v = new BigInteger(1, theirs);
        if (v.compareTo(BigInteger.ONE) <= 0 || v.compareTo(P.subtract(BigInteger.ONE)) >= 0) return false;
        if (!v.modPow(Q, P).equals(BigInteger.ONE)) return false;
        BigInteger unblinded = v.multiply(blind(!joiner).modPow(wInt, P).modInverse(P)).mod(P);
        if (unblinded.equals(BigInteger.ONE)) return false;
        // shortcut: BigInteger.modPow isn't constant-time; fine for a one-off LAN pairing with 3 tries, upgrade if pairing ever goes over the internet.
        BigInteger k = unblinded.modPow(secret, P);
        byte[] x = joiner ? fixed(mine) : fixed(v), y = joiner ? fixed(v) : fixed(mine);
        tt = sha(lp(idJ), lp(idH), lp(x), lp(y), lp(fixed(k)), lp(w));
        return true;
    }

    byte[] myConfirm() {
        return confirm(joiner);
    }

    boolean checkConfirm(byte[] theirs) {
        return theirs != null && MessageDigest.isEqual(confirm(!joiner), theirs);
    }

    byte[] sessionKey() {
        return hmac(need(), "session");
    }

    private byte[] confirm(boolean ofJoiner) {
        return hmac(hmac(need(), ofJoiner ? "confirm J" : "confirm H"), "ok");
    }

    private byte[] need() {
        if (tt == null) throw new IllegalStateException("no exchange yet");
        return tt;
    }

    /** For tests: a message whose blinding is g's (g = 1 gives the identity after unblinding). */
    static byte[] blinded(boolean fromJoiner, String code, BigInteger g) {
        return fixed(g.multiply(blind(fromJoiner).modPow(wOf(code), P)).mod(P));
    }

    /** "UDLRUD" becomes arrows for the screen. */
    static String arrows(String udlr) {
        StringBuilder b = new StringBuilder();
        for (char c : udlr.toCharArray()) b.append(c == 'U' ? '↑' : c == 'D' ? '↓' : c == 'L' ? '←' : '→');
        return b.toString();
    }

    static String newCode(SecureRandom r) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 6; i++) b.append("UDLR".charAt(r.nextInt(4)));
        return b.toString();
    }

    private static BigInteger blind(boolean j) {
        return j ? M : N;
    }

    private static BigInteger wOf(String code) {
        return new BigInteger(1, sha("welly-pair-1".getBytes(UTF8), code.getBytes(UTF8))).mod(Q);
    }

    private static BigInteger randomSecret() {
        SecureRandom r = new SecureRandom();
        BigInteger x;
        do { x = new BigInteger(2048, r); } while (x.signum() == 0 || x.compareTo(Q) >= 0);
        return x;
    }

    private static BigInteger h2g(String s) {
        byte[] all = new byte[256];
        for (int i = 0; i < 8; i++) {
            byte[] d = sha(s.getBytes(UTF8), new byte[] {(byte) i});
            System.arraycopy(d, 0, all, i * 32, 32);
        }
        return new BigInteger(1, all).mod(P).pow(2).mod(P);
    }

    private static byte[] fixed(BigInteger v) {
        byte[] b = v.toByteArray(), out = new byte[256];
        int n = Math.min(b.length, 256);
        System.arraycopy(b, b.length - n, out, 256 - n, n);
        return out;
    }

    private static byte[] minimal(BigInteger v) {
        byte[] b = v.toByteArray();
        if (b.length > 1 && b[0] == 0) return java.util.Arrays.copyOfRange(b, 1, b.length);
        return b;
    }

    private static byte[] lp(byte[] b) {
        byte[] out = new byte[4 + b.length];
        out[0] = (byte) (b.length >>> 24); out[1] = (byte) (b.length >>> 16); out[2] = (byte) (b.length >>> 8); out[3] = (byte) b.length;
        System.arraycopy(b, 0, out, 4, b.length);
        return out;
    }

    private static byte[] sha(byte[]... parts) {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            for (byte[] p : parts) d.update(p);
            return d.digest();
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] hmac(byte[] key, String label) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key, "HmacSHA256"));
            return m.doFinal(label.getBytes(UTF8));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}

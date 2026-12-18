package dev.mahit.tv;

import java.math.BigInteger;
import java.security.SecureRandom;

/** Spake2: pairing by a code: agreement, wrong code, group checks, the code's shape, the group itself, and the vector the web copy must match. */
public final class Spake2Test {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static BigInteger p() {
        return new BigInteger(1, Seal.hex(Spake2.P_HEX));
    }

    private static boolean pair(String codeJ, String codeH) {
        Spake2 j = new Spake2(true, codeJ, "J", "H");
        Spake2 h = new Spake2(false, codeH, "J", "H");
        return j.receive(h.message()) && h.receive(j.message());
    }

    private static byte[] pad(BigInteger v) {
        byte[] b = v.toByteArray(), out = new byte[256];
        int n = Math.min(b.length, 256);
        System.arraycopy(b, b.length - n, out, 256 - n, n);
        return out;
    }

    public static void main(String[] args) throws Exception {
        BigInteger p = p();
        check(p.bitLength() == 2048, "p is 2048 bits");
        check(p.isProbablePrime(40), "p is prime");
        check(p.shiftRight(1).isProbablePrime(40), "(p-1)/2 is prime");

        Spake2 j = new Spake2(true, "UDLRUD", "J", "H");
        Spake2 h = new Spake2(false, "UDLRUD", "J", "H");
        check(j.message().length == 256 && h.message().length == 256, "messages are 256 bytes");
        check(j.receive(h.message()) && h.receive(j.message()), "messages accepted");
        check(java.util.Arrays.equals(j.sessionKey(), h.sessionKey()) && j.sessionKey().length == 32, "same code, same session key");
        check(j.checkConfirm(h.myConfirm()) && h.checkConfirm(j.myConfirm()), "confirms check");
        check(!j.checkConfirm(j.myConfirm()), "own confirm is not the other's");

        Spake2 j2 = new Spake2(true, "UDLRUD", "J", "H");
        Spake2 h2 = new Spake2(false, "UDLRUU", "J", "H");
        check(j2.receive(h2.message()) && h2.receive(j2.message()), "a wrong code still passes the group check");
        check(!j2.checkConfirm(h2.myConfirm()) && !h2.checkConfirm(j2.myConfirm()), "wrong code: confirms fail");
        check(!java.util.Arrays.equals(j2.sessionKey(), h2.sessionKey()), "wrong code: keys differ");
        check(!java.util.Arrays.equals(j.sessionKey(), j2.sessionKey()), "a new exchange gives a new key");

        BigInteger nonResidue = BigInteger.valueOf(2);
        while (nonResidue.modPow(p.shiftRight(1), p).equals(BigInteger.ONE)) nonResidue = nonResidue.add(BigInteger.ONE);
        BigInteger[] bad = {BigInteger.ZERO, BigInteger.ONE, p.subtract(BigInteger.ONE), p, p.add(BigInteger.ONE), nonResidue};
        for (BigInteger v : bad) {
            Spake2 x = new Spake2(true, "UDLRUD", "J", "H");
            byte[] raw = v.bitLength() <= 2048 ? pad(v) : v.toByteArray(); // p-1 and p fit 256 bytes: really reach the range check
            check(!x.receive(raw), "refused: " + v.toString(16).substring(0, Math.min(8, v.toString(16).length())));
        }
        check(!new Spake2(true, "UDLRUD", "J", "H").receive(new byte[0]), "empty refused");
        check(!new Spake2(true, "UDLRUD", "J", "H").receive(new byte[300]), "too long refused");
        // after unblinding the value is the identity: K would be 1
        Spake2 id = new Spake2(true, "UDLRUD", "J", "H", BigInteger.valueOf(3));
        check(!id.receive(Spake2.blinded(false, "UDLRUD", BigInteger.ONE)), "identity after unblinding refused");
        Spake2 once = new Spake2(true, "UDLRUD", "J", "H");
        check(!once.receive(pad(BigInteger.ONE)), "failed receive");
        try { once.receive(h.message()); check(false, "second receive"); } catch (IllegalStateException e) { }
        try { once.sessionKey(); check(false, "key after failure"); } catch (IllegalStateException e) { }
        try { j.receive(h.message()); check(false, "second receive after success"); } catch (IllegalStateException e) { }
        try { new Spake2(true, "UDLRUD", "J", "H").myConfirm(); check(false, "confirm before receive"); } catch (IllegalStateException e) { }

        SecureRandom r = new SecureRandom();
        for (int i = 0; i < 50; i++) {
            String c = Spake2.newCode(r);
            check(c.matches("[UDLR]{6}"), "code shape " + c);
        }
        check(Spake2.arrows("UDLRUD").equals("↑↓←→↑↓"), "arrows");
        check(pair("LLLLLL", "LLLLLL"), "another code agrees");

        // vector: x = 3, y = 5, code UDLRUD, ids J and H (the web copy must give these bytes)
        Spake2 vj = new Spake2(true, "UDLRUD", "J", "H", BigInteger.valueOf(3));
        Spake2 vh = new Spake2(false, "UDLRUD", "J", "H", BigInteger.valueOf(5));
        check(vj.receive(vh.message()) && vh.receive(vj.message()), "vector exchange");
        String X = Seal.hex(vj.message()), Y = Seal.hex(vh.message()), S = Seal.hex(vj.sessionKey());
        if (args.length > 0) { System.out.println("X=" + X + "\nY=" + Y + "\nS=" + S); return; }
        check(S.equals(Seal.hex(vh.sessionKey())), "vector keys agree");
        check(X.equals(VX), "vector X");
        check(Y.equals(VY), "vector Y");
        check(S.equals(VS), "vector session key");
        System.out.println("Spake2Test OK (" + checks + " checks)");
    }

    private static final String VX = "9eae6c8e01a406503720ac3969d095c15f3797afabdfda8ae3f8dcc48875569c6a757a22f5b3b654ffb1f4e960a489d9416fe257b2478058822021473c5d16df12a148ea22d32eab29de61ded53f545ec4c74a475f74f911451661174c3226bddc86373ff13cef7c3ea44f37554d554d51507a2ca30096efd66553135a26393b7b68f181c4b789e1f587033778f6f9d30202f20bcd06b0e447b99ecb85e36228af41a7ab08a5873abb74f7d3cf441f736dd3e5451688b7be7efa3156ac28571395453678deb9dfef877496f96cda815bff5f44db46427984fedde0be118a1d6d769b5c9dbc3dc407514d2ad7e1513cf60216e0727d64057270632439046ae9bb",
        VY = "8adbcdf8eda4c53f74e16fc800c3bc410f4f779cb7306c856e8d02228b50680ff76d660e67558efb0cbcbf89bf52a8ae0f960663293fa3ecf60a08ada99effc873e9881900b41ed3b44c223d3e5cc17e9e0a42e4eeebc02bfb7ba37148554a9f915e777dc20bca54e75fd95c56b48a5eca4471569275ff06ad81f331d13f277596e9a8439434893e4815c3e07818903d1b193afdf9fa1fd6c1e36212e4aaca711b3968595f408bd50680941b8c3de60f76b50164a2203caef60cd6eeddb2c842aa9e9c6933ca0a0edad136454d99529f9a6439523e7f696a7015142bb963b97f1ec47d5a9eead5883ed18ece5179779b0dbe03967cb1bc1ea3482d3a71348b71",
        VS = "66d403aaba8cea5911ef41ea7e428d2fdc4791efce0dc1af8e803eac6e4b08db";
}

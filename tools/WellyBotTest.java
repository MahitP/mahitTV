package dev.mahit.tv;

public final class WellyBotTest {
    private static void ok(boolean v, String m) { if (!v) throw new AssertionError(m); }
    private static void near(double a, double b, double e, String m) {
        ok(Math.abs(a - b) <= e, m + ": " + a + " != " + b);
    }
    public static void main(String[] args) {
        ok(WellyBot.PROFILE_SAMPLES == 64, "64 samples");
        ok(WellyBot.COLOR == 0xff2fbfa0, "second green");
        ok(WellyBot.State.values().length == 15, "15 states");
        near(WellyBot.NOTIF_POP, 1.14, 0, "notify pop");
        near(WellyBot.BLINK_DURATION, .18, 0, "blink");
        WellyBot bot = new WellyBot();
        WellyBot.Frame f = new WellyBot.Frame();
        ok(bot.sample(0, f) == f && f.count == 64, "caller-owned frame");
        double[] pebble = f.radii.clone();
        for (WellyBot.State state : WellyBot.State.values()) {
            bot.setState(state, state.ordinal() * 2 + 1);
            bot.sample(state.ordinal() * 2 + 1.8, f);
            for (int i=0;i<64;i++) near(f.radii[i], pebble[i], 1e-12, state + " pebble " + i);
            ok(f.eyeAlpha > 0, state + " face visible");
        }
        ok(WellyBot.Expression.values().length == 16, "16 expressions");
        for (WellyBot.Expression expression : WellyBot.Expression.values()) {
            bot.setExpression(expression, 50 + expression.ordinal());
            bot.sample(50.5 + expression.ordinal(), f);
            ok(f.expression == expression, expression + " sampled");
        }
        bot.setState(WellyBot.State.NOTIFY, 0);
        bot.sample(.9, f);
        near(f.notifScale, 1, 1e-9, "canonical notify");
        bot.setState(WellyBot.State.COMET, 1);
        bot.sample(2.15, f);
        near(f.centerX, 0, 0, "stationary comet center");
        bot.setReducedMotion(true);
        bot.setState(WellyBot.State.BURST, 3);
        bot.sample(3.45, f);
        ok(f.dotCount == 0 && f.arcCount == 0 && f.eyeAlpha > 0, "reduce motion");
        // Sleepy Welly (WellyNap): asleep at first, one peek a minute that opens and closes smoothly, never above 1.
        near(WellyNap.peek(0), 0, 0, "asleep at first");
        near(WellyNap.peek(WellyNap.PEEK_FIRST_S - .01), 0, 0, "asleep until the first peek");
        near(WellyNap.peek(WellyNap.PEEK_FIRST_S + 1), 1, 0, "the eye open mid-peek");
        near(WellyNap.peek(WellyNap.PEEK_FIRST_S + WellyNap.PEEK_S + .01), 0, 0, "asleep again after it");
        near(WellyNap.peek(WellyNap.PEEK_FIRST_S + WellyNap.PEEK_EVERY_S + 1), 1, 0, "the next peek a cycle later");
        // Peek-A-Boo Welly (WellyPeek): the bubble shows the answer's first sentence, long enough to read.
        ok(WellyPeek.quip("Lights off. Enjoy the movie, I'll be here.").equals("Lights off."), "quip: the first sentence");
        ok(WellyPeek.quip("Dr. Who is on at 8").equals("Dr. Who is on at 8"), "quip: no cut at an early abbreviation");
        ok(WellyPeek.quip("  spaced\n  out  ").equals("spaced out"), "quip: whitespace tidied");
        StringBuilder longWords = new StringBuilder();
        for (int i = 0; i < 60; i++) longWords.append("word ");
        String q = WellyPeek.quip(longWords.toString());
        ok(q.length() <= 151 && q.endsWith("…") && !q.contains("wor…"), "quip: a long answer cut at a word: " + q);
        ok(WellyPeek.quip(null).isEmpty(), "quip: nothing");
        ok(WellyPeek.readFor("Lights off.", false) >= 2600 && WellyPeek.readFor("Lights off.", true) > WellyPeek.readFor("Lights off.", false),
                "read time: longer when OK opens more");
        ok(WellyPeek.readFor(q, true) <= 9000, "read time: never past 9 s");
        double last = 0;
        for (double t = WellyNap.PEEK_FIRST_S; t < WellyNap.PEEK_FIRST_S + .35; t += .01) {
            double p = WellyNap.peek(t);
            ok(p >= last - 1e-12 && p <= 1, "the peek opens without a jump at " + t);
            last = p;
        }
        ok(WellyNap.PEEK_S < WellyNap.PEEK_EVERY_S / 4, "mostly asleep");
        // The hill: its crest is where Welly lies, and it falls away on both sides to the base line.
        near(WellyNap.hillY(1152, 994, 805, 1152, 576), 805, 1e-3, "Welly's crest");
        ok(WellyNap.hillY(600, 994, 805, 1152, 576) > 805 && WellyNap.hillY(1700, 994, 805, 1152, 576) > 805, "lower either side");
        ok(WellyNap.hillY(-5000, 994, 805, 1152, 576) < 994 + 1e-3, "never below its base");
        System.out.println("WellyBot Android contract: OK");
    }
}

package dev.mahit.tv;

import java.util.Random;

/** Control Center's Sounds: each plays at a sane level, never clips, crosses from one to another and fades out to silence. */
public final class SoundscapeTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    /** RMS (0..1) of `seconds` of the sound, after it has faded in. */
    private static double rms(Soundscape.Synth s, double seconds, int[] clipped) {
        short[] pcm = new short[2048];
        double sum = 0;
        long n = 0;
        for (int i = 0; i < seconds * 44100 / 1024; i++) {
            s.block(pcm);
            for (short v : pcm) {
                sum += (v / 32768.0) * (v / 32768.0);
                n++;
                if (v == Short.MAX_VALUE || v == -Short.MAX_VALUE) clipped[0]++;
            }
        }
        return Math.sqrt(sum / n);
    }

    public static void main(String[] args) {
        for (String type : new String[] {"rain", "fire", "waves", "brown"}) {
            Soundscape.Synth s = new Soundscape.Synth(44100, new Random(7));
            s.set(type);
            int[] clipped = {0};
            rms(s, 2, clipped);   // fading in
            double level = rms(s, 13, clipped);   // a whole swell for the waves
            check(level > 0.01 && level < 0.35, type + " level " + level);
            check(clipped[0] < 10, type + " clipped " + clipped[0] + " times");
            s.set(null);
            short[] pcm = new short[2048];
            boolean done = false;
            for (int i = 0; i < 44100 / 1024 + 2 && !done; i++) done = s.block(pcm);
            check(done, type + " fades out within a second");
            check(s.block(pcm), type + " stays off");
            boolean silent = true;
            for (short v : pcm) silent &= v == 0;
            check(silent, type + " ends silent");
        }
        Soundscape.Synth s = new Soundscape.Synth(44100, new Random(1));
        s.set("rain");
        rms(s, 2, new int[1]);
        s.set("fire");
        check(rms(s, 3, new int[1]) > 0.01, "rain to fire: the fire plays");
        check(Soundscape.next("off").equals("rain") && Soundscape.next("brown").equals("off"), "the card's order");
        System.out.println("SoundscapeTest: " + checks + " checks passed");
    }
}

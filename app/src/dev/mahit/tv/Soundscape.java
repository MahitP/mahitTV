package dev.mahit.tv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

import java.util.Random;

/**
 * Control Center's Sounds: rain, a fireplace, ocean waves or brown noise, made on the TV as it plays (no files, no
 * network), after couch-tv's soundscape.js (MIT, ekagra-codes) and its recipes. It plays in the home screen's process
 * alongside whatever else plays, until it's turned off or the screen goes off (the TV turned off, or the Sleep Timer).
 */
final class Soundscape {
    private Soundscape() {}

    static final String OFF = "off";
    static final String[] TYPES = {OFF, "rain", "fire", "waves", "brown"};
    private static final int RATE = 44100, BLOCK = 1024;

    private static volatile String type = OFF;
    private static Thread player;
    private static BroadcastReceiver screenOff;

    static String current() {
        return type;
    }

    /** The next one, as OK on the card steps through them: Off → Rain → Fireplace → Ocean Waves → Brown Noise → Off. */
    static String next(String t) {
        for (int i = 0; i < TYPES.length; i++) if (TYPES[i].equals(t)) return TYPES[(i + 1) % TYPES.length];
        return OFF;
    }

    static String name(String t) {
        switch (t) {
            case "rain": return Ui.tr("Rain");
            case "fire": return Ui.tr("Fireplace");
            case "waves": return Ui.tr("Ocean Waves");
            case "brown": return Ui.tr("Brown Noise");
            default: return Ui.tr("state|Off");
        }
    }

    /** Plays `t` (OFF fades out and stops). From the UI thread. */
    static synchronized void play(Context c, String t) {
        type = t == null ? OFF : t;
        final Context app = c.getApplicationContext();
        if (OFF.equals(type)) {
            if (screenOff != null) {
                try { app.unregisterReceiver(screenOff); } catch (RuntimeException ignored) {}
                screenOff = null;
            }
            return;   // the player fades out and ends by itself
        }
        if (screenOff == null) {
            screenOff = new BroadcastReceiver() {
                @Override public void onReceive(Context ctx, Intent i) { play(ctx, OFF); }
            };
            app.registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        }
        if (player == null || !player.isAlive()) {
            player = new Thread(Soundscape::run, "Soundscape");
            player.setDaemon(true);
            player.start();
        }
    }

    private static void run() {
        AudioTrack track = null;
        try {
            int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                    .setBufferSizeInBytes(Math.max(min, BLOCK * 4 * 4))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            track.play();
            Synth synth = new Synth(RATE, new Random());
            short[] pcm = new short[BLOCK * 2];
            while (true) {
                String t = type;
                synth.set(OFF.equals(t) ? null : t);
                if (synth.block(pcm)) break;   // faded out
                track.write(pcm, 0, pcm.length);
            }
        } catch (RuntimeException e) {
            AppLog.w("sounds: " + e);
        } finally {
            if (track != null) {
                try { track.stop(); } catch (RuntimeException ignored) {}
                track.release();
            }
            synchronized (Soundscape.class) {
                if (player == Thread.currentThread()) player = null;
                if (!OFF.equals(type)) {   // turned on again as it faded out
                    player = new Thread(Soundscape::run, "Soundscape");
                    player.setDaemon(true);
                    player.start();
                }
            }
        }
    }

    /** The sounds themselves, sample by sample (no Android here, so tools/SoundscapeTest can run it). */
    static final class Synth {
        private static final float VOLUME = 0.5f, FADE_IN_S = 1.5f, FADE_OUT_S = 0.6f;
        private final int rate;
        private final Random random;
        private final Pink[] pink = {new Pink(), new Pink()}, crackleNoise = {new Pink(), new Pink()};
        private final Biquad[] a = {new Biquad(), new Biquad()}, b = {new Biquad(), new Biquad()}, pop = {new Biquad(), new Biquad()};
        private String playing;       // what the filters are set up for
        private String wanted;        // null: fade out
        private float level;          // the fade, 0..1
        private long t;               // samples since this sound started
        private float gust = 0.85f, gustTarget = 0.85f;   // rain's intensity, drifting
        private long nextGust, nextPop, popEnd;
        private float popGain, popDecay;

        Synth(int rate, Random random) {
            this.rate = rate;
            this.random = random;
        }

        void set(String t) {
            wanted = t;
        }

        /** Fills interleaved stereo; true once it has faded out to silence (the block is then silent too). */
        boolean block(short[] out) {
            int frames = out.length / 2;
            if (wanted != null && !wanted.equals(playing)) {
                if (playing == null || level <= 0) start(wanted);
            }
            boolean fadingOut = wanted == null || !wanted.equals(playing);
            if (playing == null) {
                java.util.Arrays.fill(out, (short) 0);
                return wanted == null;
            }
            if (playing.equals("waves")) {   // the swell: a 12.5 s sine moves the cutoff ±250 Hz and the level
                double lfo = Math.sin(2 * Math.PI * 0.08 * t / rate);
                for (Biquad f : a) f.lowpass(rate, (float) (350 + 250 * lfo), 0.707f);
            }
            for (int i = 0; i < frames; i++) {
                level += fadingOut ? -1f / (FADE_OUT_S * rate) : 1f / (FADE_IN_S * rate);
                level = Math.max(0, Math.min(1, level));
                if (playing.equals("rain")) {
                    if (t >= nextGust) {   // a gust or a downpour every 2.5 s, eased in over ~1.2 s
                        gustTarget = 0.75f + random.nextFloat() * 0.35f;
                        nextGust = t + (long) (2.5 * rate);
                    }
                    gust += (gustTarget - gust) / (1.2f * rate);
                }
                boolean firePop = false;
                if (playing.equals("fire")) {
                    if (t >= nextPop) {   // a crackle: a short burst of bright noise, 20 to 50 ms long
                        float f = 1800 + random.nextFloat() * 2200;
                        for (Biquad p : pop) { p.bandpass(rate, f, 3.5f); p.reset(); }
                        popGain = 0.4f + random.nextFloat() * 0.55f;
                        float len = 0.02f + random.nextFloat() * 0.03f;
                        popDecay = (float) Math.pow(0.001 / popGain, 1.0 / (len * rate));
                        popEnd = t + (long) (0.06 * rate);
                        nextPop = t + (long) ((0.12 + random.nextFloat() * 0.38) * rate);
                    }
                    firePop = t < popEnd;
                }
                for (int ch = 0; ch < 2; ch++) {
                    float x = pink[ch].next(random), y;
                    switch (playing) {
                        case "rain": y = b[ch].run(a[ch].run(x)) * 0.85f * gust; break;
                        case "waves": y = a[ch].run(x) * (float) (0.6 + 0.35 * Math.sin(2 * Math.PI * 0.08 * t / rate)); break;
                        case "fire": {
                            y = a[ch].run(x) * 0.7f;
                            if (firePop) y += pop[ch].run(crackleNoise[ch].next(random)) * popGain;
                            break;
                        }
                        default: y = a[ch].run(x);   // brown
                    }
                    float s = y * VOLUME * level;
                    out[2 * i + ch] = (short) (Math.max(-1f, Math.min(1f, s)) * 32767);
                }
                if (firePop) popGain *= popDecay;
                t++;
            }
            if (fadingOut && level <= 0) {
                playing = null;
                return wanted == null;
            }
            return false;
        }

        private void start(String s) {
            playing = s;
            t = 0;
            nextGust = 0;
            nextPop = 0;
            popEnd = 0;
            for (int ch = 0; ch < 2; ch++) {
                a[ch].reset();
                b[ch].reset();
                switch (s) {
                    case "rain": a[ch].lowpass(rate, 2400, 0.707f); b[ch].bandpass(rate, 1100, 1f); break;
                    case "fire": a[ch].lowpass(rate, 320, 0.707f); break;
                    case "waves": a[ch].lowpass(rate, 350, 0.707f); break;
                    default: a[ch].lowpass(rate, 400, 0.707f);
                }
            }
        }
    }

    /** Pink noise (Paul Kellet's refined filter), as soundscape.js makes its loop. */
    static final class Pink {
        private float b0, b1, b2, b3, b4, b5, b6;

        float next(Random r) {
            float white = r.nextFloat() * 2 - 1;
            b0 = 0.99886f * b0 + white * 0.0555179f;
            b1 = 0.99332f * b1 + white * 0.0750759f;
            b2 = 0.96900f * b2 + white * 0.1538520f;
            b3 = 0.86650f * b3 + white * 0.3104856f;
            b4 = 0.55000f * b4 + white * 0.5329522f;
            b5 = -0.7616f * b5 - white * 0.0168980f;
            float out = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362f) * 0.11f;
            b6 = white * 0.115926f;
            return out;
        }
    }

    /** One biquad (the Audio EQ Cookbook's), as Web Audio's BiquadFilterNode. */
    static final class Biquad {
        private float b0, b1, b2, a1, a2, x1, x2, y1, y2;

        void lowpass(int rate, float f, float q) {
            double w = 2 * Math.PI * Math.max(20, f) / rate, cos = Math.cos(w), alpha = Math.sin(w) / (2 * q), a0 = 1 + alpha;
            b0 = (float) ((1 - cos) / 2 / a0);
            b1 = (float) ((1 - cos) / a0);
            b2 = b0;
            a1 = (float) (-2 * cos / a0);
            a2 = (float) ((1 - alpha) / a0);
        }

        void bandpass(int rate, float f, float q) {
            double w = 2 * Math.PI * f / rate, alpha = Math.sin(w) / (2 * q), a0 = 1 + alpha;
            b0 = (float) (alpha / a0);
            b1 = 0;
            b2 = -b0;
            a1 = (float) (-2 * Math.cos(w) / a0);
            a2 = (float) ((1 - alpha) / a0);
        }

        void reset() {
            x1 = x2 = y1 = y2 = 0;
        }

        float run(float x) {
            float y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1;
            x1 = x;
            y2 = y1;
            y1 = y;
            return y;
        }
    }
}

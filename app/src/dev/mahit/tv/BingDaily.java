package dev.mahit.tv;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The wallpaper "Bing Photo of the Day" (owner's OK, 2026-12-08): Bing's daily image, kept in the cache as one file per
 * day, the older one removed once the new one is in. Only bing.com is asked, and only while that wallpaper is chosen.
 */
final class BingDaily {
    private static final String HOST = "https://www.bing.com";
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static volatile boolean fetching;
    private static volatile long failedAt;

    private BingDaily() {}

    /** Today's file, whether it's there yet or not. */
    static File today(Context c) {
        return new File(c.getCacheDir(), "bing-" + (System.currentTimeMillis() + java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis())) / 86_400_000L + ".jpg");
    }

    /** Fetches today's photo once, then calls back off the UI thread with the file, or null when it failed. */
    static void fetch(Context context, boolean small, Consumer<File> done) {
        long now = System.currentTimeMillis();
        if (fetching || now - failedAt < 10 * 60_000L && now >= failedAt) return;   // offline: try again in 10 minutes
        fetching = true;
        Context app = context.getApplicationContext();
        IO.execute(() -> {
            File out = today(app), part = new File(app.getCacheDir(), "bing.part");
            try {
                JSONObject image = new JSONObject(new String(read(HOST + "/HPImageArchive.aspx?format=js&idx=0&n=1&mkt="
                        + Ui.locale().toLanguageTag(), 64 * 1024), StandardCharsets.UTF_8)).getJSONArray("images").getJSONObject(0);
                String base = image.getString("urlbase");
                if (!base.startsWith("/th?id=")) throw new IOException("unexpected address");   // stays on bing.com
                byte[] jpg = read(HOST + base + (small ? "_1280x720.jpg" : "_1920x1080.jpg"), MAX_BYTES);
                try (OutputStream o = new FileOutputStream(part)) { o.write(jpg); }
                if (!part.renameTo(out)) throw new IOException("can't keep the photo");
                File[] old = app.getCacheDir().listFiles((d, name) -> name.startsWith("bing-") && !name.equals(out.getName()));
                if (old != null) for (File f : old) f.delete();
                done.accept(out);
            } catch (Exception e) {
                AppLog.w("bing: " + e.getMessage());
                part.delete();
                failedAt = System.currentTimeMillis();
                done.accept(null);
            } finally {
                fetching = false;
            }
        });
    }

    private static byte[] read(String url, int max) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(false);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[16384];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    out.write(buffer, 0, n);
                    if (out.size() > max) throw new IOException("too large");
                }
                return out.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }
}

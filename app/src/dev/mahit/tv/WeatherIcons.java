package dev.mahit.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.util.SparseArray;

/**
 * The forecast's symbols as bitmaps (Glance, the weather sheet): the same monochrome `Symbols.weather` that Control
 * Center, the TV tab, the screensaver, Welly and the web use, in white. Each is drawn once and kept, keyed by an int: a
 * frame only looks one up.
 */
final class WeatherIcons {
    private WeatherIcons() {}

    private static final SparseArray<Bitmap> CACHE = new SparseArray<>();

    /** The symbol for `code` (day or night) at `size` px; made on the first call, then kept. Call off onDraw first. */
    static Bitmap get(Context c, int code, boolean day, int size) {
        size = Math.max(8, Math.min(512, size));
        String name = Symbols.weather(code, day);
        int key = (name.hashCode() & 0xFFFFF) * 1024 + size;
        Bitmap b = CACHE.get(key);
        if (b != null) return b;
        b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        float point = Symbols.pointSizeForHeight(c, name, size * 0.8f), w = Symbols.width(c, name, point);
        if (w > size * 0.92f) point *= size * 0.92f / w;   // a wide one (a cloud) fits the square too
        Symbols.draw(c, new Canvas(b), name, size / 2f, size / 2f, point, 0xFFFFFFFF);
        if (CACHE.size() > 64) CACHE.clear();
        CACHE.put(key, b);
        return b;
    }
}

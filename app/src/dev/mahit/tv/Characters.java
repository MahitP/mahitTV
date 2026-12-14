package dev.mahit.tv;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Profile characters (tvOS 26's, our way): Welly's family as profile pictures, each its own colour, backdrop and mood,
 * drawn from WellyBot's poses, so nothing is bundled. A profile's choice is its own setting ("character", read through
 * ProfileManager.character); the web's twin is CHARACTERS in web/profiles.js. Keep the two tables in step.
 */
final class Characters {
    private Characters() {}

    static final String[] IDS = {"welly-1", "welly-2", "welly-3", "welly-4", "welly-5", "welly-6", "welly-7", "welly-8"};
    private static final String[] NAMES = {"character|Welly", "character|Sunny", "character|Berry", "character|Sky",
            "character|Plum", "character|Ember", "character|Moss", "character|Snooze"};
    private static final int[] BODY = {0xFF2FBFA0, 0xFFF2A516, 0xFFE85A8C, 0xFF3D8BE8, 0xFF8B62E8, 0xFFF2683C, 0xFF5FA83A, 0xFF6A7BEA};
    private static final int[] TOP = {0xFFD8F5EC, 0xFFFFF1CC, 0xFFFFE0EA, 0xFFDDEBFF, 0xFFEDE4FF, 0xFFFFE6D9, 0xFFE6F5D6, 0xFF26346A};
    private static final int[] BOTTOM = {0xFF9FE3CF, 0xFFFFD98A, 0xFFFFB3CB, 0xFFA9CCFF, 0xFFCDB8FF, 0xFFFFC2A6, 0xFFC2E3A3, 0xFF0E1530};
    private static final WellyBot.Expression[] MOOD = {WellyBot.Expression.HEUREUX, WellyBot.Expression.CONTENT,
            WellyBot.Expression.LOVE, WellyBot.Expression.CURIEUX, WellyBot.Expression.MALICIEUX,
            WellyBot.Expression.SURPRIS, WellyBot.Expression.CLIN, WellyBot.Expression.ENDORMI};

    /** IDS' position of id, -1 when it isn't one. */
    static int index(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return i;
        return -1;
    }

    static String name(String id) {
        int i = index(id);
        return i < 0 ? "" : Ui.tr(NAMES[i]);
    }

    /** The character as a square picture, size px wide (the caller cuts it to its shape). Null for an unknown id. */
    static Bitmap square(String id, int size) {
        int i = index(id);
        if (i < 0 || size <= 0) return null;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new LinearGradient(0, 0, 0, size, TOP[i], BOTTOM[i], Shader.TileMode.CLAMP));
        c.drawRect(0, 0, size, size, paint);
        paint.setShader(null);

        // Welly at rest in its mood, looking out (no motion: a still frame of the pose).
        WellyBot bot = new WellyBot();
        bot.setReducedMotion(true);
        bot.setExpression(MOOD[i], 0);
        WellyBot.Frame f = bot.sample(2, new WellyBot.Frame());
        f.lid = 1;
        float r = size * 0.34f, cx = size / 2f, cy = size * 0.52f;
        paint.setColor(0x26000000);   // a soft shadow where it sits
        c.drawOval(new RectF(cx - r * 0.75f, cy + r * 0.88f, cx + r * 0.75f, cy + r * 1.06f), paint);
        WellyDraw draw = new WellyDraw();
        draw.color = BODY[i];
        c.save();
        c.translate(cx, cy);
        draw.draw(c, f, r, 0, null, 1);
        c.restore();
        return out;
    }
}

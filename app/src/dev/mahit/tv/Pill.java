package dev.mahit.tv;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * The one notice: the home screen's smoke pill with a bell, on every screen instead of the grey system Toast. On the
 * home screen it joins HomeView's queue; anywhere else it's drawn over the window, under the top edge, for six
 * seconds, a newer one replacing it.
 */
final class Pill extends View {
    private static final int SMOKE = 0xFF111113;
    private static final long SHOW_MS = 6000;

    static void show(Context c, String text) {
        if (text == null || text.isEmpty()) return;
        if (c instanceof HomeActivity) { ((HomeActivity) c).toast(text); return; }
        if (!(c instanceof Activity)) return;
        Activity a = (Activity) c;
        ViewGroup content = a.findViewById(android.R.id.content);
        if (content == null) return;
        Pill pill = null;
        for (int i = 0; i < content.getChildCount(); i++) if (content.getChildAt(i) instanceof Pill) pill = (Pill) content.getChildAt(i);
        if (pill == null) {
            pill = new Pill(a);
            content.addView(pill, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        pill.say(text);
    }

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final Runnable hide = () -> animate().alpha(0).setDuration(Spring.instant ? 0 : 450).start();
    private String text = "";
    private StaticLayout layout;

    private Pill(Context c) {
        super(c);
        setAlpha(0);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        rim.setStyle(Paint.Style.STROKE);
    }

    private void say(String t) {
        text = t;
        layout = null;
        bringToFront();
        announceForAccessibility(t);
        animate().cancel();
        setTranslationY(-16 * k());
        animate().alpha(1).translationY(0).setDuration(Spring.instant ? 0 : 300).start();
        removeCallbacks(hide);
        postDelayed(hide, SHOW_MS);
        invalidate();
    }

    private float k() { return Math.max(1, getWidth()) / 1920f; }

    @Override protected void onDraw(Canvas c) {
        if (getWidth() == 0 || text.isEmpty()) return;
        float k = k();
        if (layout == null) {
            TextPaint p = new TextPaint(Ui.text(Ui.medium, 26 * k, 0xF2FFFFFF));
            int width = (int) Math.min(720 * k, Math.ceil(Layout.getDesiredWidth(text, p)));
            layout = StaticLayout.Builder.obtain(text, 0, text.length(), p, Math.max(1, width))
                    .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build();
        }
        float padX = 28 * k, padY = 18 * k, icon = 26 * k, iconW = Symbols.width(getContext(), "bell", icon);
        float tw = layout.getWidth() + iconW + 16 * k, th = layout.getHeight(), top = 124 * k;
        box.set((getWidth() - tw) / 2f - padX, top, (getWidth() + tw) / 2f + padX, top + th + 2 * padY);
        float r = Math.min(box.height() / 2, 32 * k);
        fill.setColor(Ui.alpha(SMOKE, 0.82f));
        c.drawRoundRect(box, r, r, fill);
        rim.setStrokeWidth(1.5f * k);
        rim.setColor(0x24FFFFFF);
        c.drawRoundRect(box, r, r, rim);
        Symbols.draw(getContext(), c, "bell", box.left + padX + iconW / 2, box.centerY(), icon, 0xEBFFFFFF);
        c.save();
        c.translate(box.left + padX + iconW + 16 * k, box.top + padY);
        layout.draw(c);
        c.restore();
    }
}

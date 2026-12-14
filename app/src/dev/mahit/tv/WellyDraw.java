package dev.mahit.tv;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * Draws one WellyBot frame (the bloub pebble, its projected eyes, arcs, dots and notification bubble) centred on the
 * canvas origin, at radius r. Shared by Welly's tab (WellyView) and the Sleepy Welly screensaver (WellyNap); every
 * path, paint and matrix is owned here, so drawing allocates nothing.
 */
final class WellyDraw {
    private final Path body = new Path(), eyeHole = new Path(), notif = new Path();
    private final RectF oval = new RectF();
    private final Matrix eyeMatrix = new Matrix();
    private final float[] values = new float[9];
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), eye = new Paint(Paint.ANTI_ALIAS_FLAG),
            ring = new Paint(Paint.ANTI_ALIAS_FLAG);

    WellyDraw() {
        fill.setStyle(Paint.Style.FILL);
        eye.setStyle(Paint.Style.FILL);
        eye.setColor(0xFFFFFFFF);
        ring.setStyle(Paint.Style.STROKE);
    }

    /** The body's colour (Welly's teal; a profile character's own, Characters). */
    int color = WellyBot.COLOR;

    /** The body's outline from the last draw (in the canvas's coordinates at that time), for a focus ring. */
    Path body() { return body; }

    /**
     * Draws f at the origin. outline, when given, strokes the body under its fill (Welly's focus ring). alpha fades the
     * whole figure (0..1).
     */
    void draw(Canvas c, WellyBot.Frame f, float r, double seconds, Paint outline, float alpha) {
        int saved = c.save();
        c.rotate((float) Math.toDegrees(f.rotation));
        c.scale((float) f.bodyScaleX, (float) f.bodyScaleY);
        if (f.arcCount > 0) {
            ring.setStrokeWidth(Math.max(1, r * .045f));
            ring.setColor(0x942FBFA0);
            ring.setAlpha(Math.round(0x94 * alpha));
            for (int i = 0; i < f.arcCount; i++) {
                float a = (float) (seconds * (80 + i * 5) + i * 360f / f.arcCount), s = r * (1.18f + i * .075f);
                oval.set(-s, -s, s, s);
                c.drawArc(oval, a, 97, false, ring);
            }
        }
        if (f.dotCount > 0 && f.dotsBehind) dots(c, f, r, seconds, alpha);
        body.reset();
        body.setFillType(Path.FillType.WINDING);
        for (int i = 0; i < WellyBot.PROFILE_SAMPLES; i++) {
            double a = i * Math.PI * 2 / WellyBot.PROFILE_SAMPLES;
            float x = (float) ((f.centerX + Math.cos(a) * f.radii[i]) * r);
            float y = (float) ((f.centerY + Math.sin(a) * f.radii[i]) * r);
            if (i == 0) body.moveTo(x, y); else body.lineTo(x, y);
        }
        body.close();
        if (outline != null) c.drawPath(body, outline);
        fill.setColor(color);
        fill.setAlpha(Math.round(255 * (float) f.bodyAlpha * alpha));
        c.drawPath(body, fill);
        if (f.eyeAlpha > .001) {
            c.save();
            c.clipPath(body);
            eye.setAlpha(Math.round(255 * (float) f.eyeAlpha * alpha));
            eye(c, f, 0, r);
            eye(c, f, 1, r);
            c.restore();
        }
        if (f.dotCount > 0 && !f.dotsBehind) dots(c, f, r, seconds, alpha);
        if (f.notifScale > 0) {
            notif.reset();
            notif.setFillType(Path.FillType.EVEN_ODD);
            float nx = (float) (f.notifX * r), ny = (float) (f.notifY * r), nr = (float) (f.notifR * f.notifScale * r);
            notif.addCircle(nx, ny, nr, Path.Direction.CW);
            notif.addCircle(nx - .11f * r, ny + .12f * r, .095f * r, Path.Direction.CW);
            fill.setColor(WellyBot.NOTIF_BLUE);
            fill.setAlpha(Math.round(255 * alpha));
            c.drawPath(notif, fill);
        }
        c.restoreToCount(saved);
    }

    /** Bloub's spherical tangent frame, projected orthographically. */
    private void eye(Canvas c, WellyBot.Frame f, int index, float r) {
        double yaw = Math.toRadians(f.gazeYaw), pitch = Math.toRadians(f.gazePitch), roll = Math.toRadians(f.gazeRoll);
        double sy = Math.sin(yaw), cy = Math.cos(yaw), sp = Math.sin(pitch), cp = Math.cos(pitch);
        double fx = sy * cp, fy = -sp, rx = cy, ry = 0, rz = -sy;
        double dx = sy * sp, dy = cp, dz = cy * sp, cr = Math.cos(roll), sr = Math.sin(roll);
        double rx0 = rx, ry0 = ry;
        rx = rx0 * cr + dx * sr; ry = ry0 * cr + dy * sr;
        dx = dx * cr - rx0 * sr; dy = dy * cr - ry0 * sr;
        double split = Math.toRadians((index == 0 ? -1 : 1) * f.eyeSplit), cs = Math.cos(split), ss = Math.sin(split);
        double ex = (f.centerX + fx * cs + rx * ss) * r, ey = (f.centerY + fy * cs + ry * ss) * r;
        double erx = rx * cs - fx * ss, ery = ry * cs - fy * ss;
        double tilt = Math.toRadians(index == 0 ? f.eyeTilt0 : f.eyeTilt1), ct = Math.cos(tilt), st = Math.sin(tilt);
        double ma = erx * ct + dx * st, mb = ery * ct + dy * st, mc = -erx * st + dx * ct, md = -ery * st + dy * ct;
        double open = index == 0 ? f.eyeOpen0 : f.eyeOpen1;
        double blink = .06 + .94 * f.lid * open;
        float w = (float) ((index == 0 ? f.eyeW0 : f.eyeW1) * r), h = (float) ((index == 0 ? f.eyeH0 : f.eyeH1) * r);
        eyeHole.reset();
        oval.set(-w * .5f, -h * .5f, w * .5f, h * .5f);
        float radius = Math.min(w, h) * .5f;
        eyeHole.addRoundRect(oval, radius, radius, Path.Direction.CW);
        values[0] = (float) ma; values[1] = (float) mc; values[2] = (float) ex;
        values[3] = (float) (mb * blink); values[4] = (float) (md * blink); values[5] = (float) ey;
        values[6] = 0; values[7] = 0; values[8] = 1;
        eyeMatrix.setValues(values);
        eyeHole.transform(eyeMatrix);
        c.drawPath(eyeHole, eye);
    }

    private void dots(Canvas c, WellyBot.Frame f, float r, double seconds, float alpha) {
        fill.setColor(color);
        fill.setAlpha(Math.round((f.dotsBehind ? 184 : 255) * alpha));
        for (int i = 0; i < f.dotCount; i++) {
            double a = i * Math.PI * 2 / f.dotCount + seconds * .45;
            float distance = r * (1.05f + .18f * (i % 4));
            c.drawCircle((float) Math.cos(a) * distance, (float) Math.sin(a) * distance, r * (.08f + .03f * (i % 3)), fill);
        }
    }
}

package dev.mahit.tv;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;

import java.io.File;

/** Muted, non-interactive Aerial playback.  The activity owns its lifecycle. */
final class WallpaperVideoView extends TextureView implements TextureView.SurfaceTextureListener {
    private MediaPlayer player;
    private Surface surface;
    private File source;
    private Runnable failed, rendering;
    private long generation;

    WallpaperVideoView(Context context) {
        super(context);
        setSurfaceTextureListener(this);
        setFocusable(false); setFocusableInTouchMode(false); setKeepScreenOn(false);
        setVisibility(INVISIBLE);
    }

    /** Plays `next`; `onRendering` runs once its first frame is on screen, `onFailed` if it can't play. */
    void show(File next, Runnable onRendering, Runnable onFailed) {
        generation++;
        source = next; failed = onFailed; rendering = onRendering;
        if (next == null || !next.isFile()) { fail(generation); return; }
        setVisibility(VISIBLE);
        if (isAvailable()) start(generation, next);
    }

    /** The time-of-day grade (Wallpaper.grade) as the layer's colour filter: no extra pass, the GPU applies it. */
    void grade(float[] matrix) {
        if (matrix == null) { setLayerPaint(null); return; }
        android.graphics.Paint paint = new android.graphics.Paint();
        paint.setColorFilter(new android.graphics.ColorMatrixColorFilter(matrix));
        setLayerPaint(paint);
    }

    void hide() {
        generation++; source = null; failed = null; rendering = null;
        if (player != null) { try { player.reset(); } catch (IllegalStateException ignored) { } }
        setVisibility(INVISIBLE);
    }

    void release() {
        generation++; source = null; failed = null; rendering = null;
        if (player != null) { player.reset(); player.release(); player = null; }
        if (surface != null) { surface.release(); surface = null; }
        setVisibility(INVISIBLE);
    }

    private void start(final long token, final File requested) {
        if (requested == null || surface == null || token != generation || requested != source) return;
        try {
            if (player != null) { player.reset(); player.release(); }
            player = new MediaPlayer();
            player.setSurface(surface); player.setVolume(0f, 0f); player.setLooping(true);
            player.setOnVideoSizeChangedListener((p, width, height) -> crop(width, height));
            player.setOnPreparedListener(p -> {
                if (token != generation || requested != source || getVisibility() != VISIBLE) return;
                crop(p.getVideoWidth(), p.getVideoHeight()); p.start();
            });
            player.setOnErrorListener((p, what, extra) -> { AppLog.w("aerial video: error " + what + "/" + extra); fail(token); return true; });
            player.setOnInfoListener((p, what, extra) -> {
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && token == generation && rendering != null) {
                    Runnable r = rendering;
                    rendering = null;
                    r.run();
                }
                return false;
            });
            player.setDataSource(source.getAbsolutePath()); player.prepareAsync();
        } catch (Exception e) { AppLog.w("aerial video: " + e); fail(token); }
    }

    private void crop(int videoWidth, int videoHeight) {
        int width = getWidth(), height = getHeight();
        if (videoWidth <= 0 || videoHeight <= 0 || width <= 0 || height <= 0) return;
        float scale = Math.max((float) width / videoWidth, (float) height / videoHeight);
        Matrix matrix = new Matrix();
        matrix.setScale(scale, scale);
        matrix.postTranslate((width - videoWidth * scale) / 2f, (height - videoHeight * scale) / 2f);
        setTransform(matrix);
    }
    private void fail(long token) {
        if (token != generation) return;
        Runnable r = failed;
        hide();
        if (r != null) r.run();
    }
    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) { surface = new Surface(texture); start(generation, source); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) { if (player != null) crop(player.getVideoWidth(), player.getVideoHeight()); }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) { hide(); if (surface != null) { surface.release(); surface = null; } return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) { }
}

package dev.mahit.tv;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.FrameLayout;

/**
 * The Top Shelf's muted trailer (docs/notes/TODO.md Phase 6): YouTube's embedded player in a WebView under the home screen, which
 * fades its still photo out once the trailer really plays. Never focusable: the remote's keys stay with the home screen.
 * The WebView is made on the first trailer and destroyed when the home screen leaves (it holds tens of MB).
 */
final class TrailerView extends FrameLayout {
    /** Not playing this long after the request (no WebView, YouTube refused, a slow network): it's given up. */
    private static final long START_MS = 15_000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WebView web;
    private Runnable playing, ended;
    private long generation;

    TrailerView(Context c) {
        super(c);
        setFocusable(false);
        setVisibility(INVISIBLE);
        setBackgroundColor(Color.BLACK);
    }

    /** Plays the YouTube video `id` muted; `onPlaying` once its frames show, `onEnded` when it ends or can't play. */
    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    void play(String id, Runnable onPlaying, Runnable onEnded) {
        stop();
        final long token = ++generation;
        playing = onPlaying;
        ended = onEnded;
        try {
            if (web == null) {
                web = new WebView(getContext());
                web.setFocusable(false);
                web.setFocusableInTouchMode(false);
                web.setBackgroundColor(Color.BLACK);
                WebSettings s = web.getSettings();
                s.setJavaScriptEnabled(true);
                s.setMediaPlaybackRequiresUserGesture(false);
                addView(web, new LayoutParams(-1, -1));
            }
            // The page only reports the player's state (an int); the methods check it's still this trailer.
            web.removeJavascriptInterface("Trailer");
            web.addJavascriptInterface(new Object() {
                @JavascriptInterface public void state(int state) { handler.post(() -> changed(token, state)); }
            }, "Trailer");
            setVisibility(VISIBLE);
            // An https base: YouTube's player wants a Referer (error 153 without one), and this is Welly's own site.
            web.loadDataWithBaseURL("https://tv.mahit.dev/", page(id), "text/html", "utf-8", null);
            handler.postDelayed(() -> { if (token == generation && playing != null) finish(token); }, START_MS);
        } catch (RuntimeException e) {   // no WebView on this TV, or it failed to load
            AppLog.w("trailer: " + e);
            finish(token);
        }
    }

    void stop() {
        generation++;
        playing = ended = null;
        handler.removeCallbacksAndMessages(null);
        if (web != null) web.loadUrl("about:blank");
        setVisibility(INVISIBLE);
    }

    /** The home screen left: the WebView goes (it's made again for the next trailer). */
    void release() {
        stop();
        if (web == null) return;
        removeView(web);
        web.destroy();
        web = null;
    }

    private void changed(long token, int state) {
        if (token != generation) return;
        if (state == 1 && playing != null) {   // YT.PlayerState.PLAYING: the title card, logo and pause symbol fade first, so a moment later
            Runnable r = playing;
            playing = null;
            handler.postDelayed(() -> { if (token == generation) r.run(); }, 4000);
        } else if (state == 0 || state < -1) {  // ENDED, or the player's error
            finish(token);
        }
    }

    /** Ended or failed: the home screen stops it once its photo is back over it (no black flash); stopped here if no one asks. */
    private void finish(long token) {
        if (token != generation) return;
        Runnable r = ended;
        generation++;
        playing = ended = null;
        handler.removeCallbacksAndMessages(null);
        if (r != null) r.run();
        else stop();
    }

    /** The best of TMDB's videos for a preview: a YouTube Trailer, official first, then a Teaser; "" if none. Pure, for tests. */
    static String pickTrailer(org.json.JSONArray videos) {
        String best = "";
        int bestRank = 0;
        for (int i = 0; videos != null && i < videos.length(); i++) {
            org.json.JSONObject v = videos.optJSONObject(i);
            if (v == null || !"YouTube".equals(v.optString("site"))) continue;
            String id = v.optString("key");
            if (!id.matches("[A-Za-z0-9_-]{6,20}")) continue;   // it goes into the player's page
            String type = v.optString("type");
            int rank = ("Trailer".equals(type) ? 4 : "Teaser".equals(type) ? 2 : 0) + (v.optBoolean("official") ? 1 : 0);
            if (rank > bestRank && rank >= 2) {
                best = id;
                bestRank = rank;
            }
        }
        return best;
    }

    /** A link to one YouTube video (a pick from a channel's feed, a trailer): HomeApps opens it in SmartTube where it's installed. Pure, for tests. */
    static boolean youTubeVideo(String uri) {
        return uri != null && uri.matches("https?://(www\\.|m\\.)?(youtube\\.com/(watch\\?|shorts/|embed/)|youtu\\.be/)\\S+");
    }

    /** The player, 20 % larger than the screen so YouTube's corners (logo, title) fall outside it. `id` is checked. */
    static String page(String id) {
        if (!id.matches("[A-Za-z0-9_-]{6,20}")) throw new IllegalArgumentException("video id");
        return "<!doctype html><html><head><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<style>html,body{margin:0;height:100%;overflow:hidden;background:#000}"
                + "#p{position:absolute;left:-10%;top:-10%;width:120%;height:120%;border:0;pointer-events:none}</style></head><body><div id=p></div><script>"
                + "var s=document.createElement('script');s.src='https://www.youtube.com/iframe_api';"
                + "s.onerror=function(){Trailer.state(-2)};document.head.appendChild(s);"
                + "function onYouTubeIframeAPIReady(){new YT.Player('p',{videoId:'" + id + "',host:'https://www.youtube-nocookie.com',"
                + "playerVars:{autoplay:1,mute:1,controls:0,disablekb:1,fs:0,iv_load_policy:3,playsinline:1,rel:0,origin:'https://tv.mahit.dev'},"
                + "events:{onReady:function(e){e.target.mute();e.target.playVideo()},"
                + "onStateChange:function(e){Trailer.state(e.data)},onError:function(){Trailer.state(-2)}}})}"
                + "</script></body></html>";
    }
}

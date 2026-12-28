package com.tiktok.lyrics;

import android.content.Context;
import android.os.SystemClock;
import android.view.ViewGroup;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.util.Collections;
import java.util.Locale;

/**
 * A music video from YouTube, in YouTube's own embedded player, muted and kept in step with the song.
 * It lies behind the code, filling an upright screen and shown whole on a wide one, with the player's
 * buttons and captions hidden.
 * YouTube's developer rules allow neither covering nor stripping its player, so this matters if the
 * app is published or searches with an API key.
 */
final class YouTubeVideo extends WebView {
    interface Host {
        void moved();   // the player came or went, so the page over it has to be drawn again
        void refused(); // YouTube won't play this one inside an app
    }

    // Runs in the page: keeps the player at t seconds. A jump takes a moment, so it aims that far ahead
    // (lead, learned from where the last one landed), and it allows more slack each time one misses.
    static final String SYNC = "var lead=0.3,moved=0,judge=false,misses=0;"
            + "function sync(t,play){if(refused)return 1;if(!ready)return 0;"
            + "var s=player.getPlayerState(),d=player.getDuration(),now=Date.now(),"
            + "to=Math.max(0,d>0?Math.min(t,d):t),off=player.getCurrentTime()-to,gap=Math.abs(off);"
            + "if(play&&t>=0&&!(d>0&&t>=d)){if(s!=1&&s!=3)player.playVideo();"
            + "if(s!=1||now-moved<(gap>2?500:1500))return 0;"
            + "if(judge){judge=false;if(gap<5)lead=Math.max(0,Math.min(4,lead-off*0.7))}"
            + "if(gap>0.25*(1+misses)){player.seekTo(t+lead,true);moved=now;judge=true;"
            + "misses=Math.min(3,misses+1)}else misses=0}"
            + "else{judge=false;if(s==1)player.pauseVideo();"
            + "if((s==1||s==2)&&gap>0.15)player.seekTo(to,true)}"
            + "return 0}";
    // Runs inside YouTube's frame, which the page's own script can't reach. Title, logo, buttons,
    // spinner, end cards and captions are all siblings of the box that holds the picture.
    private static final String PICTURE_ONLY = "var s=document.createElement('style');"
            + "s.textContent='.html5-video-player>:not(.html5-video-container){display:none!important}';"
            + "document.documentElement.appendChild(s);";

    private final Host host;
    private final String origin; // YouTube turns away players whose app doesn't say who it is
    private boolean loaded, wasPlaying;
    private long sentAt;
    private float sent;
    private float aspect = VideoFrame.WIDE; // the video's width over height
    private final Runnable moved = new Runnable() {
        public void run() { host.moved(); }
    };

    YouTubeVideo(Context c, Host host) {
        super(c);
        this.host = host;
        origin = "https://" + c.getPackageName();
        getSettings().setJavaScriptEnabled(true);
        getSettings().setDomStorageEnabled(true);
        getSettings().setMediaPlaybackRequiresUserGesture(false); // it is muted, and the song drives it
        setBackgroundColor(0xFF000000);
        setVisibility(GONE);
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
            WebViewCompat.addDocumentStartJavaScript(this, PICTURE_ONLY,
                    Collections.singleton("https://www.youtube.com"));
    }

    boolean loaded() {
        return loaded;
    }

    float aspect() {
        return aspect;
    }

    void load(String id, float shape) {
        loaded = true;
        aspect = shape;
        sentAt = 0;
        setVisibility(VISIBLE);
        loadDataWithBaseURL(origin, page(id), "text/html", "utf-8", null);
        post(moved); // later: this may be called while a frame is being drawn
    }

    void clear() {
        if (!loaded) return;
        loaded = false;
        loadUrl("about:blank");
        setVisibility(GONE);
        post(moved);
    }

    /** The screen is going away: the player is taken down for good. */
    void close() {
        loaded = false;
        removeCallbacks(moved);
        if (getParent() != null) ((ViewGroup) getParent()).removeView(this);
        destroy();
    }

    private boolean tilted;

    /** Moves the picture as the matrix says (in view pixels); null lets it fill the screen again. */
    void frame(android.graphics.Matrix m) {
        if (!loaded || m == null && !tilted) return;
        tilted = m != null;
        String css = "none";
        if (tilted) {
            float d = getResources().getDisplayMetrics().density; // the page counts in its own pixels
            m.preScale(d, d);
            m.postScale(1 / d, 1 / d);
            float[] v = new float[9];
            m.getValues(v);
            css = String.format(Locale.US, "matrix3d(%.9f,%.9f,0,%.9f,%.9f,%.9f,0,%.9f,0,0,1,0,%.9f,%.9f,0,%.9f)",
                    v[0], v[3], v[6], v[1], v[4], v[7], v[2], v[5], v[8]);
        }
        evaluateJavascript("var f=document.getElementById('f');if(f){f.style.transform='" + css
                + "';f.firstChild.className='" + (tilted ? "c" : "") + "'}", null);
    }

    /** Called with every frame: a pause or a seek goes through at once, the rest twice a second. */
    void sync(float at, boolean playing) {
        if (!loaded) return;
        long now = SystemClock.uptimeMillis();
        float expected = sent + (wasPlaying ? (now - sentAt) / 1000f : 0);
        if (playing == wasPlaying && Math.abs(at - expected) < (playing ? 0.3f : 0.05f)
                && now - sentAt < 500) return;
        sentAt = now;
        sent = at;
        wasPlaying = playing;
        evaluateJavascript(String.format(Locale.US, "window.sync&&sync(%.2f,%b)", at, playing),
                new ValueCallback<String>() {
                    public void onReceiveValue(String answer) {
                        if (!"1".equals(answer) || !loaded) return;
                        clear();
                        host.refused();
                    }
                });
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE || !loaded) return;
        evaluateJavascript("window.player&&player.pauseVideo&&player.pauseVideo()", null); // no playing unseen
        wasPlaying = false;
        sentAt = 0;
    }

    /** CSS for a box of the video's shape that just fits the page, times zoom. */
    private String fitted(float zoom) {
        return String.format(Locale.US, "{width:min(%.3fvw,%.3fvh);height:min(%.3fvh,%.3fvw)}",
                100 * zoom, 100 * zoom * aspect, 100 * zoom, 100 * zoom / aspect);
    }

    private String page(String id) {
        // what covers an upright screen: at least all of it, both ways
        String cover = String.format(Locale.US, "width:max(100vw,%.3fvh);height:max(100vh,%.3fvw)",
                100 * aspect, 100 / aspect);
        return "<!DOCTYPE html><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<style>html,body{margin:0;width:100%;height:100%;overflow:hidden;background:#000}"
                // #w has the video's shape, centred: it fills an upright screen, and on a wide one it is
                // ZOOM times the size that just fits; the tube (.c) takes it at exactly that size
                + "#w{position:absolute;left:50%;top:50%;transform:translate(-50%,-50%);"
                + "width:100vw;height:100vh;" + cover + "}"
                + "@media(orientation:landscape){#w" + fitted(VideoFrame.ZOOM) + "}"
                + "iframe{display:block;width:100%;height:100%;border:0}"
                + "#f{position:absolute;left:0;top:0;width:100%;height:100%;overflow:hidden;transform-origin:0 0}"
                + "#w.c" + fitted(1) + "</style>"
                + "<div id=f><div id=w><div id=p></div></div></div>"
                + "<script src=https://www.youtube.com/iframe_api></script><script>"
                + "var player,ready=false,refused=false;"
                + "function onYouTubeIframeAPIReady(){player=new YT.Player('p',{width:'100%',height:'100%',"
                + "videoId:'" + id + "',playerVars:{controls:0,disablekb:1,fs:0,rel:0,playsinline:1,"
                + "origin:'" + origin + "'},events:{onReady:function(){player.mute();ready=true},"
                + "onError:function(){refused=true}}})}"
                + SYNC
                + "</script>";
    }
}

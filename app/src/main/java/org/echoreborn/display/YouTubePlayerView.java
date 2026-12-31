package org.echoreborn.display;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.echoreborn.display.core.music.YouTubeSession;

import java.util.Locale;

/**
 * YouTube's own embedded player in a system WebView, exactly as YouTube
 * supplies it: standard controls, adverts and links, nothing drawn over it.
 * The WebView exists only while there is something to play, because it is the
 * largest single use of memory in the app.
 */
final class YouTubePlayerView implements YouTubeSession.Player {
    /** YouTube identifies embedding apps by this address: the package name as an https origin. */
    private static final String ORIGIN = "https://org.echoreborn.display";
    private static final String TAG = "EchoRebornYouTube";
    private static final String SCRIPT = "https://www.youtube.com/iframe_api";
    /** The emulator check may stand in for YouTube from this device itself, never from anywhere else. */
    private static String script = SCRIPT;
    static void standIn(String url) { script = url.matches("http://127\\.0\\.0\\.1:\\d+/[a-z_.]+") ? url : SCRIPT; }

    private final Context context;
    private final FrameLayout root;
    private final Handler main = new Handler(Looper.getMainLooper());
    private YouTubeSession session;
    private WebView web;
    private boolean ready;
    private String pending;
    private boolean heldBeforeReady;
    private int volume = 100;
    /** The player remembers its last volume by itself, even a turned-down one from a player since closed, so each video is told. */
    private boolean volumeTold;
    private int left, top, width, height;
    private View fullscreen;
    private WebChromeClient.CustomViewCallback leaveFullscreen;

    YouTubePlayerView(Context context, FrameLayout root) { this.context = context; this.root = root; }
    void bind(YouTubeSession s) { session = s; }

    // ------------------------------------------------------------ placement, in screen pixels

    /** Zero size hides it; the session has already been paused by then. */
    void place(int l, int t, int w, int h) {
        if (l == left && t == top && w == width && h == height) return;
        left = l; top = t; width = w; height = h;
        main.post(this::applyPlace);
    }
    private void applyPlace() {
        if (web == null) return;
        if (width == 0) { web.setVisibility(View.INVISIBLE); return; }
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(width, height);
        p.leftMargin = left; p.topMargin = top;
        web.setLayoutParams(p); web.setVisibility(View.VISIBLE);
    }

    // ------------------------------------------------------------ YouTubeSession.Player

    @Override public void load(String videoId, double from) {
        heldBeforeReady = false; volumeTold = false;
        String call = "go('" + videoId + "'," + String.format(Locale.ROOT, "%.1f", Math.max(0, from)) + ")";
        if (web == null) { pending = call; create(); }
        else if (ready) run(call); else pending = call;
    }
    @Override public void play() { run("sound(true)"); }
    @Override public void pause() { if (pending != null) heldBeforeReady = true; run("sound(false)"); }
    @Override public void volume(int percent) { volume = percent; run("player.setVolume(" + percent + ")"); }
    @Override public void close() {
        exitFullscreen();
        ready = false; pending = null;
        if (web == null) return;
        WebView old = web; web = null;
        root.removeView(old); old.stopLoading(); old.loadUrl("about:blank"); old.destroy();
    }
    void background(boolean hidden) { if (web != null) { if (hidden) web.onPause(); else web.onResume(); } }
    private void run(String js) { if (web != null && ready) web.evaluateJavascript("try{" + js + "}catch(e){}", null); }

    /** YouTube's player was seen misplacing its controls on version 83 and working on current ones; it relies on layout features from about 90 on. */
    static boolean engineOld(Context c) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(" (\\d{2,3})\\.").matcher(engine(c));
        return m.find() && Integer.parseInt(m.group(1)) < 90;
    }
    static String engine(Context c) {
        try { android.content.pm.PackageInfo p = WebView.getCurrentWebViewPackage(); return p == null ? "none" : p.packageName + " " + p.versionName; }
        catch (RuntimeException e) { return "none"; }
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void create() {
        try { web = new WebView(context); }
        catch (RuntimeException e) { Log.e(TAG, "WebView unavailable", e); main.post(() -> { if (session != null) session.onPlayerGone(); }); return; }
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false); // playback always follows a tap or a spoken request
        s.setAllowFileAccess(false); s.setAllowContentAccess(false); s.setGeolocationEnabled(false);
        if (!script.equals(SCRIPT)) s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        web.setBackgroundColor(0xff000000);
        web.setHorizontalScrollBarEnabled(false); web.setVerticalScrollBarEnabled(false);
        // Only plain numbers arrive through this bridge, and it can only report on playback.
        web.addJavascriptInterface(new Bridge(web), "Echo");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (!r.isForMainFrame()) return false;
                // Links inside the player open in a browser, never in place of this page.
                if (r.hasGesture()) try { context.startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (RuntimeException ignored) { }
                return true;
            }
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                Log.w(TAG, "Renderer gone, crashed=" + d.didCrash());
                if (v == web) { exitFullscreen(); root.removeView(web); web.destroy(); web = null; ready = false; if (session != null) session.onPlayerGone(); }
                return true; // keep the clock, timers and alarms running
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onShowCustomView(View view, CustomViewCallback callback) {
                if (fullscreen != null) { callback.onCustomViewHidden(); return; }
                fullscreen = view; leaveFullscreen = callback;
                root.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            @Override public void onHideCustomView() { exitFullscreen(); }
        });
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(Math.max(1, width), Math.max(1, height));
        p.leftMargin = left; p.topMargin = top;
        root.addView(web, p);
        web.setVisibility(width == 0 ? View.INVISIBLE : View.VISIBLE);
        web.loadDataWithBaseURL(ORIGIN + "/", page(fit()), "text/html", "utf-8", null);
    }
    boolean exitFullscreen() {
        if (fullscreen == null) return false;
        View v = fullscreen; fullscreen = null; root.removeView(v);
        WebChromeClient.CustomViewCallback c = leaveFullscreen; leaveFullscreen = null; if (c != null) c.onCustomViewHidden();
        return true;
    }

    /** One page pixel per 480-line unit, so the player's own window is 200 pixels or more whatever the screen density. */
    private double fit() {
        int h = root.getHeight();
        double density = context.getResources().getDisplayMetrics().density;
        return h <= 0 ? 1 : Math.max(1, density * 480 / h);
    }
    private static String page(double fit) {
        String language = "es".equals(Locale.getDefault().getLanguage()) ? "es" : "en";
        return "<!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>"
            + "<meta name='referrer' content='strict-origin-when-cross-origin'>"
            + "<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p{position:absolute;left:0;top:0;border:0;"
            + String.format(Locale.ROOT, "width:%.2f%%;height:%.2f%%;transform-origin:0 0;transform:scale(%.4f)", 100 * fit, 100 * fit, 1 / fit) + "}</style></head>"
            + "<body><div id='p'></div><script>"
            + "var player,timer,live=false,next=null,held=0;"
            + "function go(id,at){held=0;if(!player){make(id,at);}else if(!live){next={videoId:id,startSeconds:at};}else{player.loadVideoById({videoId:id,startSeconds:at});}}"
            // A pause asked for while the video is still starting must win over its autoplay.
            + "function sound(on){held=on?0:Date.now();if(live){if(on)player.playVideo();else player.pauseVideo();}}"
            + "function make(id,at){player=new YT.Player('p',{width:'100%',height:'100%',videoId:id,"
            + "playerVars:{autoplay:1,controls:1,playsinline:1,rel:0,start:Math.floor(at),origin:'" + ORIGIN + "',hl:'" + language + "'},"
            + "events:{onReady:function(){live=true;Echo.started();var f=document.getElementById('p');Echo.size(f.clientWidth,f.clientHeight);if(next){player.loadVideoById(next);next=null;}if(held)player.pauseVideo();else player.playVideo();},"
            + "onStateChange:function(e){if(e.data==1&&held&&Date.now()-held<2500){player.pauseVideo();return;}if(e.data==1)held=0;Echo.state(e.data);tell();},"
            + "onError:function(e){Echo.error(e.data);},onAutoplayBlocked:function(){Echo.blocked();}}});"
            + "if(!timer)timer=setInterval(tell,1000);}"
            + "function tell(){try{if(player.getPlayerState()==1)Echo.time(player.getCurrentTime(),player.getDuration());}catch(e){}}"
            + "function onYouTubeIframeAPIReady(){Echo.ready();}"
            + "</script><script src='" + script + "' onerror='Echo.error(-1)'></script></body></html>";
    }

    private final class Bridge {
        private final WebView owner;
        Bridge(WebView owner) { this.owner = owner; }
        private void post(Runnable r) { main.post(() -> { if (web == owner && session != null) r.run(); }); }
        @JavascriptInterface public void ready() { post(() -> { Log.i(TAG, "ready"); ready = true; if (pending != null) { String p = pending; pending = null; run(p); if (heldBeforeReady) run("sound(false)"); } }); }
        @JavascriptInterface public void started() { post(() -> { Log.i(TAG, "started"); volume(volume); }); }
        @JavascriptInterface public void size(int w, int h) { Log.i(TAG, "size " + w + "x" + h); }
        @JavascriptInterface public void state(int s) { post(() -> { Log.i(TAG, "state " + s); if (s == 1 && !volumeTold) { volumeTold = true; volume(volume); } session.onState(s); }); }
        @JavascriptInterface public void time(double at, double length) { post(() -> session.onTime(at, length)); }
        @JavascriptInterface public void error(int code) { post(() -> { Log.w(TAG, "error " + code + " with " + engine(context)); session.onError(code); }); }
        @JavascriptInterface public void blocked() { post(() -> { Log.w(TAG, "autoplay blocked"); session.onAutoplayBlocked(); }); }
    }
}

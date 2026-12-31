package ir.mahyar.gray;

import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Size;
import android.webkit.*;
import java.io.*;
import java.util.HashMap;
import org.json.*;

public class MainActivity extends Activity {
    static WebView web;
    private ValueCallback<Uri[]> picker;

    static void js(String code) {
        WebView w = web;
        if (w != null) w.post(() -> w.evaluateJavascript(code, null));
    }

    static Uri song(long id) {
        return ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);
    }

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { js("a.pause()"); }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xFF000000);
        getWindow().setNavigationBarColor(0xFF000000);
        web = new WebView(this);
        web.setBackgroundColor(0xFF000000);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) { return serve(r.getUrl()); }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                picker = cb;
                startActivityForResult(p.createIntent(), 1);
                return true;
            }
        });
        setContentView(web);
        web.loadUrl("https://app.gray/index.html");
        registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        String perm = Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_AUDIO" : "android.permission.READ_EXTERNAL_STORAGE";
        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{perm}, 2);
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) { js("window.loadNative&&loadNative()"); }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (picker != null) picker.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
        picker = null;
    }

    @Override public void onBackPressed() {
        web.evaluateJavascript("!!(window.goBack&&goBack())", v -> { if (!"true".equals(v)) moveTaskToBack(true); });
    }

    @Override protected void onDestroy() {
        unregisterReceiver(noisy);
        stopService(new Intent(this, PlayerService.class));
        web.destroy();
        web = null;
        super.onDestroy();
    }

    private WebResourceResponse serve(Uri u) {
        if (!"app.gray".equals(u.getHost())) return null;
        String path = u.getPath().substring(1);
        try {
            if (path.startsWith("s/")) {
                Uri s = song(Long.parseLong(path.substring(2)));
                return new WebResourceResponse(getContentResolver().getType(s), null, getContentResolver().openInputStream(s));
            }
            if (path.startsWith("c/")) {
                Bitmap art = getContentResolver().loadThumbnail(song(Long.parseLong(path.substring(2))), new Size(512, 512), null);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                art.compress(Bitmap.CompressFormat.JPEG, 90, out);
                return new WebResourceResponse("image/jpeg", null, new ByteArrayInputStream(out.toByteArray()));
            }
            String type = path.endsWith(".css") ? "text/css" : path.endsWith(".woff2") ? "font/woff2" : "text/html";
            return new WebResourceResponse(type, "utf-8", getAssets().open(path));
        } catch (Exception e) {
            try {
                if (path.startsWith("c/")) return new WebResourceResponse("image/svg+xml", "utf-8", getAssets().open("nocover.svg"));
            } catch (IOException ignored) { }
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", new HashMap<>(), new ByteArrayInputStream(new byte[0]));
        }
    }

    class Bridge {
        @JavascriptInterface public String songs() {
            JSONArray out = new JSONArray();
            String[] cols = {"_id", "_display_name", "_size", "date_modified", "title", "artist", "album", "duration"};
            try (Cursor c = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols, "is_music != 0", null, "date_added DESC")) {
                while (c != null && c.moveToNext()) {
                    String artist = c.getString(5);
                    out.put(new JSONObject().put("id", c.getLong(0)).put("name", c.getString(1)).put("size", c.getLong(2))
                            .put("lastModified", c.getLong(3) * 1000).put("title", c.getString(4))
                            .put("artist", "<unknown>".equals(artist) ? "" : artist).put("album", c.getString(6))
                            .put("dur", c.getLong(7) / 1000.0));
                }
            } catch (Exception ignored) { }
            return out.toString();
        }

        @JavascriptInterface public void meta(String title, String artist, String art) {
            PlayerService.title = title;
            PlayerService.artist = artist;
            if (art.startsWith("data:image/png")) {
                byte[] d = Base64.decode(art.substring(art.indexOf(',') + 1), Base64.DEFAULT);
                PlayerService.art = BitmapFactory.decodeByteArray(d, 0, d.length);
            }
            push();
        }

        @JavascriptInterface public void state(boolean playing, double pos, double dur, double rate, boolean changed) {
            PlayerService.playing = playing;
            PlayerService.pos = (long) (pos * 1000);
            PlayerService.dur = (long) (dur * 1000);
            PlayerService.rate = (float) rate;
            if (changed || PlayerService.me == null) push();
            else web.post(() -> { if (PlayerService.me != null) PlayerService.me.sync(); });
        }

        @JavascriptInterface public void share(String id) {
            Intent i = new Intent(Intent.ACTION_SEND).setType("audio/*")
                    .putExtra(Intent.EXTRA_STREAM, song(Long.parseLong(id))).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, null));
        }

        private void push() {
            try { startForegroundService(new Intent(MainActivity.this, PlayerService.class)); } catch (Exception ignored) { }
        }
    }
}

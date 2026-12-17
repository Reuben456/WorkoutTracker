package com.joy.workouttracker;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Base64;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * Hosts the UI in assets/index.html and exposes a bridge ("Android") for
 * timers, the gym auto-start watcher, and private pump photos.
 */
public class MainActivity extends Activity {

    private static final int BG = 0xFF08090B;
    private static final int REQ_PHOTO = 42;

    private WebView web;
    private String launchAction;

    static Intent actionIntent(Context ctx, String action) {
        return new Intent(ctx, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("action", action);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        launchAction = getIntent().getStringExtra("action");

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }

        web = new WebView(this);
        web.setBackgroundColor(BG);
        web.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(new Bridge(), "Android");
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String a = intent.getStringExtra("action");
        if (a != null) {
            launchAction = a;
            web.evaluateJavascript("window.onLaunchAction && onLaunchAction()", null);
        }
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.handleBack ? String(handleBack()) : 'false'", v -> {
            if (v == null || !v.contains("true")) finish();
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PHOTO) return;
        SharedPreferences p = getSharedPreferences("photo", MODE_PRIVATE);
        String name = p.getString("pending", null);
        if (!PhotoProvider.validName(name)) {
            p.edit().remove("pending").apply();
            return;
        }
        // The camera wrote to a temp file, so a cancelled retake never wipes the photo already there.
        File dir = PhotoProvider.dir(this);
        File part = new File(dir, PhotoProvider.partName(name));
        File dest = new File(dir, name);
        boolean ok = resultCode == RESULT_OK && part.length() > 0;
        if (ok) {
            //noinspection ResultOfMethodCallIgnored
            dest.delete();
            ok = part.renameTo(dest);
        }
        //noinspection ResultOfMethodCallIgnored
        part.delete();
        // Keep the result in prefs: if Android killed the app while the camera was open,
        // the page reloads and picks it up from there.
        try {
            p.edit().remove("pending")
                    .putString("result", new JSONObject().put("name", name).put("ok", ok).toString())
                    .apply();
        } catch (JSONException ignored) {}
        web.evaluateJavascript("window.onPhotoResult && onPhotoResult()", null);
    }

    private SharedPreferences gymPrefs() {
        return getSharedPreferences(GymWatchService.PREFS, MODE_PRIVATE);
    }

    private List<ResolveInfo> launcherApps() {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        return getPackageManager().queryIntentActivities(i, 0);
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private boolean gymWatchEnabled() {
        String on = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        String me = new ComponentName(this, GymWatchService.class).flattenToString();
        return on != null && on.toLowerCase().contains(me.toLowerCase());
    }

    private static Bitmap rotate(Bitmap b, File f) {
        try {
            int o = new ExifInterface(f.getAbsolutePath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            int deg = o == ExifInterface.ORIENTATION_ROTATE_90 ? 90 : o == ExifInterface.ORIENTATION_ROTATE_180 ? 180
                    : o == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
            if (deg == 0) return b;
            Matrix m = new Matrix();
            m.postRotate(deg);
            return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        } catch (IOException e) {
            return b;
        }
    }

    private class Bridge {
        // ---- timers ----
        @JavascriptInterface
        public void alarm(String tag, int delayMs) {
            AlarmReceiver.schedule(MainActivity.this, tag, delayMs);
        }

        @JavascriptInterface
        public void cancel(String tag) {
            AlarmReceiver.cancel(MainActivity.this, tag);
        }

        @JavascriptInterface
        public void keepScreenOn(boolean on) {
            runOnUiThread(() -> {
                if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }

        // ---- gym auto-start ----
        @JavascriptInterface
        public void setWorkoutState(String activeStart) {
            gymPrefs().edit().putString("active", activeStart).apply();
        }

        @JavascriptInterface
        public String takeAction() {
            String a = launchAction;
            launchAction = null;
            return a == null ? "" : a;
        }

        @JavascriptInterface
        public String gymStatus() throws JSONException {
            SharedPreferences p = gymPrefs();
            String pkg = p.getString("pkg", "");
            if (pkg.isEmpty()) {
                // Pre-select VivaGym if it's installed.
                for (ResolveInfo r : launcherApps()) {
                    String cand = r.activityInfo.packageName;
                    if (cand.toLowerCase().contains("vivagym")) {
                        pkg = cand;
                        p.edit().putString("pkg", pkg).apply();
                        break;
                    }
                }
            }
            return new JSONObject()
                    .put("enabled", gymWatchEnabled())
                    .put("pkg", pkg)
                    .put("label", pkg.isEmpty() ? "" : appLabel(pkg))
                    .put("mode", p.getString("mode", "notify"))
                    .toString();
        }

        @JavascriptInterface
        public String listApps() throws JSONException {
            PackageManager pm = getPackageManager();
            JSONArray out = new JSONArray();
            launcherApps().stream()
                    .filter(r -> !r.activityInfo.packageName.equals(getPackageName()))
                    .sorted((a, b) -> a.loadLabel(pm).toString().compareToIgnoreCase(b.loadLabel(pm).toString()))
                    .forEach(r -> {
                        try {
                            out.put(new JSONObject().put("pkg", r.activityInfo.packageName).put("label", r.loadLabel(pm).toString()));
                        } catch (JSONException ignored) {}
                    });
            return out.toString();
        }

        @JavascriptInterface
        public void setGym(String pkg, String mode) {
            gymPrefs().edit().putString("pkg", pkg).putString("mode", mode).apply();
        }

        @JavascriptInterface
        public void openAccessibility() {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        }

        @JavascriptInterface
        public void openAppInfo() {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }

        // ---- private pump photos ----
        /** Opens the camera for one pose of a photo set: pump_<setTime>_<pose>.jpg. */
        @JavascriptInterface
        public void takePose(String setTime, String pose) {
            String name = "pump_" + setTime + "_" + pose + ".jpg";
            if (!setTime.matches("\\d{1,15}") || !PhotoProvider.validName(name)) return;
            runOnUiThread(() -> {
                getSharedPreferences("photo", MODE_PRIVATE).edit().putString("pending", name).apply();
                Uri uri = Uri.parse("content://" + getPackageName() + ".photos/" + PhotoProvider.partName(name));
                Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                        .putExtra(MediaStore.EXTRA_OUTPUT, uri)
                        .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                i.setClipData(ClipData.newRawUri("", uri));
                try {
                    startActivityForResult(i, REQ_PHOTO);
                } catch (ActivityNotFoundException e) {
                    getSharedPreferences("photo", MODE_PRIVATE).edit().remove("pending").apply();
                    web.evaluateJavascript("toast('No camera app found')", null);
                }
            });
        }

        /** The last camera result ({name, ok}) or "" — handed out once. */
        @JavascriptInterface
        public String photoResult() {
            SharedPreferences p = getSharedPreferences("photo", MODE_PRIVATE);
            String r = p.getString("result", "");
            p.edit().remove("result").apply();
            return r;
        }

        @JavascriptInterface
        public String listPhotos() throws JSONException {
            File[] files = PhotoProvider.dir(MainActivity.this).listFiles();
            JSONArray out = new JSONArray();
            if (files == null) return out.toString();
            Arrays.sort(files, (a, b) -> b.getName().compareTo(a.getName()));
            for (File f : files) {
                if (!PhotoProvider.validName(f.getName()) || f.length() == 0) continue;
                String[] parts = f.getName().replace(".jpg", "").split("_");
                long t = Long.parseLong(parts[1]);
                out.put(new JSONObject().put("name", f.getName()).put("t", t).put("pose", parts.length > 2 ? parts[2] : ""));
            }
            return out.toString();
        }

        @JavascriptInterface
        public String photo(String name, int maxDim) {
            if (!PhotoProvider.validName(name)) return "";
            File f = new File(PhotoProvider.dir(MainActivity.this), name);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= maxDim) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (b == null) return "";
            b = rotate(b, f);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 85, out);
            return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
        }

        @JavascriptInterface
        public void deletePhoto(String name) {
            if (PhotoProvider.validName(name)) {
                //noinspection ResultOfMethodCallIgnored
                new File(PhotoProvider.dir(MainActivity.this), name).delete();
            }
        }
    }
}

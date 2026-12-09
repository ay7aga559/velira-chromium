package app.velira.installer;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Velira small installer: detects abi/language/density, downloads only
 *  matching split files from the GitHub Releases manifest, verifies
 *  SHA-256, installs them together in one PackageInstaller session. */
public class MainActivity extends Activity {
    // Private activation server (Cloudflare Worker). No public file links:
    // downloads require a valid activation code bound to this device.
    static final String SERVER_BASE =
        "https://velira-activation.adhash894.workers.dev";

    private TextView status;
    private ProgressBar bar;
    private Button action;
    private EditText codeInput;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 64, 48, 48);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView title = new TextView(this);
        title.setText("Velira");
        title.setTextSize(32);
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        TextView sub = new TextView(this);
        sub.setText("مثبّت Velira — يفحص جهازك ويحمّل الملفات المناسبة فقط");
        sub.setGravity(Gravity.CENTER);
        root.addView(sub);
        codeInput = new EditText(this);
        codeInput.setHint("كود التفعيل  VELIRA-XXXX-XXXX-XXXX");
        codeInput.setText(getSharedPreferences("velira", MODE_PRIVATE)
            .getString("activation_code", ""));
        root.addView(codeInput);
        status = new TextView(this);
        status.setText(deviceInfo());
        status.setPadding(0, 32, 0, 16);
        ScrollView sv = new ScrollView(this);
        sv.addView(status);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        bar = new ProgressBar(this, null,
            android.R.attr.progressBarStyleHorizontal);
        bar.setVisibility(ProgressBar.GONE);
        root.addView(bar);
        action = new Button(this);
        action.setText("تثبيت / تحديث Velira");
        action.setOnClickListener(v -> start());
        root.addView(action);
        setContentView(root);
    }

    private String deviceInfo() {
        return "المعالج: " + abi() + "\nاللغة: " + language()
            + "\nكثافة الشاشة: " + densityBucket()
            + " (" + getResources().getDisplayMetrics().densityDpi + "dpi)"
            + "\nأندرويد: " + Build.VERSION.RELEASE;
    }

    private String abi() {
        return Build.SUPPORTED_ABIS.length > 0
            ? Build.SUPPORTED_ABIS[0] : "universal";
    }

    private String language() {
        return Locale.getDefault().getLanguage();
    }

    private String densityBucket() {
        int dpi = getResources().getDisplayMetrics().densityDpi;
        if (dpi <= 160) return "mdpi";
        if (dpi <= 240) return "hdpi";
        if (dpi <= 320) return "xhdpi";
        if (dpi <= 480) return "xxhdpi";
        return "xxxhdpi";
    }

    private void log(String s) {
        runOnUiThread(() -> status.append("\n" + s));
    }

    private void start() {
        if (Build.VERSION.SDK_INT >= 26
                && !getPackageManager().canRequestPackageInstalls()) {
            log("اسمح بالتثبيت من هذا المصدر أولاً.");
            startActivity(new Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:" + getPackageName())));
            return;
        }
        action.setEnabled(false);
        bar.setVisibility(ProgressBar.VISIBLE);
        bar.setIndeterminate(true);
        new Thread(() -> {
            try { runInstall(); }
            catch (Exception e) { log("خطأ: " + e.getMessage()); }
            runOnUiThread(() -> {
                action.setEnabled(true);
                bar.setVisibility(ProgressBar.GONE);
            });
        }).start();
    }

    private void runInstall() throws Exception {
        String code = codeInput.getText().toString().trim();
        if (code.isEmpty()) throw new Exception("أدخل كود التفعيل أولاً");
        getSharedPreferences("velira", MODE_PRIVATE).edit()
            .putString("activation_code", code).apply();
        log("جارٍ التحقق من كود التفعيل…");
        JSONObject req = new JSONObject();
        req.put("code", code);
        req.put("deviceId", android.provider.Settings.Secure.getString(
            getContentResolver(),
            android.provider.Settings.Secure.ANDROID_ID));
        req.put("abi", abi());
        req.put("language", language());
        req.put("density", densityBucket());
        JSONObject m = new JSONObject(postJson(
            SERVER_BASE + "/api/activate", req.toString()));
        log("الإصدار: " + m.optString("versionName")
            + " (" + m.optInt("versionCode") + ")");
        JSONArray files = m.getJSONArray("files");
        List<JSONObject> chosen = new ArrayList<>();
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.getJSONObject(i);
            if (matches(f)) chosen.add(f);
        }
        if (chosen.isEmpty())
            throw new Exception("لا توجد ملفات مناسبة لهذا الجهاز");
        List<File> apks = new ArrayList<>();
        for (JSONObject f : chosen) {
            String name = f.getString("name");
            log("تحميل " + name + "…");
            File out = new File(getCacheDir(), name);
            download(f.getString("url"), out);
            String sha = sha256(out);
            String want = f.optString("sha256", "");
            if (want.length() > 0 && !want.equalsIgnoreCase(sha)) {
                out.delete();
                throw new Exception("فشل التحقق من " + name);
            }
            log("تم التحقق من " + name);
            apks.add(out);
        }
        installTogether(apks);
    }

    private boolean matches(JSONObject f) {
        String a = f.optString("abi", "universal");
        if (!a.equals("universal") && !a.equals(abi())
                && !contains(Build.SUPPORTED_ABIS, a)) return false;
        String l = f.optString("language", "any");
        if (!l.equals("any") && !l.equals(language())) return false;
        String d = f.optString("density", "any");
        if (!d.equals("any") && !d.equals(densityBucket())) return false;
        return true;
    }

    private boolean contains(String[] arr, String v) {
        for (String s : arr) if (s.equals(v)) return true;
        return false;
    }

    private String postJson(String url, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection)
            new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("content-type", "application/json");
        c.setConnectTimeout(15000); c.setReadTimeout(15000);
        try (OutputStream os = c.getOutputStream()) {
            os.write(body.getBytes("UTF-8"));
        }
        int rc = c.getResponseCode();
        InputStream in = rc == 200 ? c.getInputStream() : c.getErrorStream();
        java.io.ByteArrayOutputStream bos =
            new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        while (in != null && (n = in.read(buf)) > 0) bos.write(buf, 0, n);
        String text = bos.toString("UTF-8");
        if (rc != 200) throw new Exception("رفض السيرفر: " + text);
        return text;
    }

    private String fetchText(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection)
            new URL(url).openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(15000);
        if (c.getResponseCode() != 200)
            throw new Exception("HTTP " + c.getResponseCode());
        InputStream in = c.getInputStream();
        java.io.ByteArrayOutputStream bos =
            new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return bos.toString("UTF-8");
    }

    private void download(String url, File out) throws Exception {
        HttpURLConnection c = (HttpURLConnection)
            new URL(url).openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(60000);
        if (c.getResponseCode() != 200)
            throw new Exception("HTTP " + c.getResponseCode());
        try (InputStream in = c.getInputStream();
             OutputStream os = new FileOutputStream(out)) {
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
    }

    private String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte x : md.digest()) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    private void installTogether(List<File> apks) throws Exception {
        PackageInstaller pi = getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
            new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName("app.velira.browser");
        int sessionId = pi.createSession(params);
        try (PackageInstaller.Session session = pi.openSession(sessionId)) {
            for (File apk : apks) {
                try (OutputStream os = session.openWrite(
                        apk.getName(), 0, apk.length());
                     InputStream in = new FileInputStream(apk)) {
                    byte[] buf = new byte[65536]; int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    session.fsync(os);
                }
            }
            Intent intent = new Intent(this, MainActivity.class);
            intent.setAction("app.velira.installer.INSTALL_RESULT");
            PendingIntent pending = PendingIntent.getActivity(this,
                sessionId, intent,
                PendingIntent.FLAG_UPDATE_CURRENT
                    | PendingIntent.FLAG_MUTABLE);
            log("جارٍ التثبيت… وافق على نافذة النظام.");
            session.commit(pending.getIntentSender());
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && "app.velira.installer.INSTALL_RESULT"
                .equals(intent.getAction())) {
            int st = intent.getIntExtra(
                PackageInstaller.EXTRA_STATUS, -999);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) startActivity(confirm);
            } else if (st == PackageInstaller.STATUS_SUCCESS) {
                status.append("\nتم تثبيت Velira بنجاح ✅");
            } else {
                status.append("\nفشل التثبيت: " + intent.getStringExtra(
                    PackageInstaller.EXTRA_STATUS_MESSAGE));
            }
        }
    }
}

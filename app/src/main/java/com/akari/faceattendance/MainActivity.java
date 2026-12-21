package com.akari.faceattendance;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslCertificate;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;

public class MainActivity extends Activity {
    public static final String EXTRA_RELOAD = "reload";
    private static final int REQ_CAMERA = 10;
    private static final int REQ_FILES = 11;
    private static final long RETRY_MS = 10_000;

    private Prefs prefs;
    private WebView web;
    private View offline, progress;
    private TextView offlineDetail;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private PermissionRequest pendingPermission;
    private ValueCallback<Uri[]> fileCallback;
    private boolean certDialogOpen = false;
    private boolean mainFrameFailed = false;

    // 5 taps in the top-left corner open the settings
    private int cornerTaps = 0;
    private long firstTapAt = 0;

    private final Runnable retry = this::reload;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        if (!prefs.isConfigured()) {
            startActivity(new Intent(this, SettingsActivity.class));
            finish();
            return;
        }
        setContentView(R.layout.activity_main);
        web = findViewById(R.id.web);
        offline = findViewById(R.id.offline);
        progress = findViewById(R.id.progress);
        offlineDetail = findViewById(R.id.offline_detail);
        findViewById(R.id.retry).setOnClickListener(v -> reload());

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setupWebView();
        applyMode();
        web.loadUrl(prefs.startUrl());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.getBooleanExtra(EXTRA_RELOAD, false) && web != null) {
            prefs = new Prefs(this);
            applyMode();
            web.loadUrl(prefs.startUrl());
        }
    }

    /** Kiosk: full screen + optional screen pinning. Admin: normal app. */
    private void applyMode() {
        if (prefs.isKiosk()) {
            hideSystemBars();
            if (prefs.lockApp()) {
                try { startLockTask(); } catch (Exception ignored) { }
            }
        } else {
            showSystemBars();
            try { stopLockTask(); } catch (Exception ignored) { }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);   // camera preview starts by itself
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setTextZoom(100);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, false);

        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        web.setDownloadListener((url, ua, cd, mime, len) ->
            toast("Downloads (CSV, backup): buksan ang system sa PC browser."));
    }

    private boolean isOurServer(Uri u) {
        return u != null && "https".equalsIgnoreCase(u.getScheme())
            && prefs.host().equalsIgnoreCase(u.getHost());
    }

    // ------------------------------------------------------------------ WebViewClient
    private class Client extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri u = request.getUrl();
            if (isOurServer(u)) return false;            // stay inside the app
            if (!prefs.isKiosk()) {                       // admin mode: open others outside
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
            }
            return true;                                  // kiosk: block leaving the system
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            mainFrameFailed = false;
            progress.setVisibility(View.VISIBLE);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            progress.setVisibility(View.GONE);
            if (!mainFrameFailed) {
                offline.setVisibility(View.GONE);
                handler.removeCallbacks(retry);
            }
            CookieManager.getInstance().flush();
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (request.isForMainFrame()) showOffline(String.valueOf(error.getDescription()));
        }

        /** Self-signed server certificate: trust it once (after confirming), then only that one. */
        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            Uri u = Uri.parse(error.getUrl());
            String fp = fingerprint(error.getCertificate());
            if (!isOurServer(u) || fp == null) {
                handler.cancel();
                return;
            }
            String trusted = prefs.trustedCert();
            if (fp.equals(trusted)) {
                handler.proceed();
                return;
            }
            if (certDialogOpen) {
                handler.cancel();
                return;
            }
            certDialogOpen = true;
            boolean changed = !trusted.isEmpty();
            String msg = (changed
                ? "BABALA: Nagbago ang certificate ng server. Kung hindi mo pinalitan ang certificate (hal. bagong IP o reinstall), huwag i-trust.\n\n"
                : "Unang connect sa " + prefs.server() + ".\nSelf-signed ang certificate ng server. I-check na ito ang server ninyo bago i-trust.\n\n")
                + "SHA-256 fingerprint:\n" + fp;
            AlertDialog.Builder b = new AlertDialog.Builder(MainActivity.this)
                .setTitle(changed ? "Nagbago ang certificate" : "I-trust ang server?")
                .setMessage(msg)
                .setCancelable(false)
                .setNegativeButton("Huwag", (d, w) -> {
                    certDialogOpen = false;
                    handler.cancel();
                    showOffline("Hindi na-trust ang certificate ng server.");
                });
            if (changed) {
                b.setPositiveButton("I-trust (kailangan ng PIN)", (d, w) -> askPin(() -> {
                    certDialogOpen = false;
                    prefs.setTrustedCert(fp);
                    handler.proceed();
                }, () -> {
                    certDialogOpen = false;
                    handler.cancel();
                    showOffline("Hindi na-trust ang certificate ng server.");
                }));
            } else {
                b.setPositiveButton("I-trust", (d, w) -> {
                    certDialogOpen = false;
                    prefs.setTrustedCert(fp);
                    handler.proceed();
                });
            }
            b.show();
        }
    }

    private static String fingerprint(SslCertificate cert) {
        try {
            X509Certificate x509;
            if (Build.VERSION.SDK_INT >= 29) {
                x509 = cert.getX509Certificate();
            } else {
                byte[] der = SslCertificate.saveState(cert).getByteArray("x509-certificate");
                if (der == null) return null;
                Certificate c = CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
                x509 = (X509Certificate) c;
            }
            if (x509 == null) return null;
            byte[] d = MessageDigest.getInstance("SHA-256").digest(x509.getEncoded());
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < d.length; i++) {
                if (i > 0) sb.append(':');
                sb.append(String.format("%02X", d[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ WebChromeClient
    private class Chrome extends WebChromeClient {
        /** The page asks for the camera (face scan / enrollment). */
        @Override
        public void onPermissionRequest(PermissionRequest request) {
            runOnUiThread(() -> {
                boolean wantsCamera = false;
                for (String r : request.getResources()) {
                    if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) wantsCamera = true;
                }
                if (!wantsCamera || !isOurServer(request.getOrigin())) {
                    request.deny();
                    return;
                }
                if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                    request.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
                } else {
                    pendingPermission = request;
                    requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
                }
            });
        }

        /** "Upload photo(s)" in face enrollment (admin mode). */
        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (fileCallback != null) fileCallback.onReceiveValue(null);
            fileCallback = callback;
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
            try {
                startActivityForResult(Intent.createChooser(i, "Pumili ng larawan"), REQ_FILES);
            } catch (Exception e) {
                fileCallback = null;
                return false;
            }
            return true;
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_CAMERA || pendingPermission == null) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            pendingPermission.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
        } else {
            pendingPermission.deny();
            toast("Kailangan ang camera para sa face check-in. Payagan sa Settings > Apps > Akari Face > Permissions.");
        }
        pendingPermission = null;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_FILES || fileCallback == null) return;
        Uri[] result = null;
        if (resultCode == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                int n = data.getClipData().getItemCount();
                result = new Uri[n];
                for (int k = 0; k < n; k++) result[k] = data.getClipData().getItemAt(k).getUri();
            } else if (data.getData() != null) {
                result = new Uri[]{data.getData()};
            }
        }
        fileCallback.onReceiveValue(result);
        fileCallback = null;
    }

    // ------------------------------------------------------------------ offline / reload
    private void showOffline(String detail) {
        mainFrameFailed = true;
        progress.setVisibility(View.GONE);
        offline.setVisibility(View.VISIBLE);
        offlineDetail.setText(prefs.server() + "\n" + (detail == null ? "" : detail) + "\nSusubukan ulit pagkalipas ng 10 segundo…");
        handler.removeCallbacks(retry);
        handler.postDelayed(retry, RETRY_MS);
    }

    private void reload() {
        handler.removeCallbacks(retry);
        String current = web.getUrl();
        if (current == null || current.startsWith("data:") || current.startsWith("about:") || mainFrameFailed) {
            web.loadUrl(prefs.startUrl());
        } else {
            web.reload();
        }
    }

    // ------------------------------------------------------------------ hidden settings access
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
            float corner = 90 * getResources().getDisplayMetrics().density;
            if (ev.getX() < corner && ev.getY() < corner) {
                long now = System.currentTimeMillis();
                if (now - firstTapAt > 3000) { cornerTaps = 0; firstTapAt = now; }
                if (++cornerTaps >= 5) {
                    cornerTaps = 0;
                    askPin(this::openSettings, null);
                }
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    private void askPin(Runnable onOk, Runnable onCancel) {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("PIN");
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        input.setPadding(pad, pad / 2, pad, pad / 2);
        new AlertDialog.Builder(this)
            .setTitle("Settings PIN")
            .setView(input)
            .setPositiveButton("OK", (d, w) -> {
                if (input.getText().toString().equals(prefs.pin())) {
                    onOk.run();
                } else {
                    toast("Mali ang PIN.");
                    if (onCancel != null) onCancel.run();
                }
            })
            .setNegativeButton("Kanselahin", (d, w) -> { if (onCancel != null) onCancel.run(); })
            .setCancelable(false)
            .show();
    }

    private void openSettings() {
        try { stopLockTask(); } catch (Exception ignored) { }
        startActivity(new Intent(this, SettingsActivity.class));
    }

    @Override
    public void onBackPressed() {
        if (prefs.isKiosk()) return;                 // kiosk: back does nothing
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    // ------------------------------------------------------------------ full screen
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && prefs != null && prefs.isKiosk()) hideSystemBars();
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    @SuppressWarnings("deprecation")
    private void showSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(true);
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) c.show(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        }
    }

    // ------------------------------------------------------------------ lifecycle
    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
        if (prefs != null && prefs.isKiosk()) hideSystemBars();
    }

    @Override
    protected void onPause() {
        if (web != null) web.onPause();
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (web != null) web.destroy();
        super.onDestroy();
    }

    private void toast(String msg) { Toast.makeText(this, msg, Toast.LENGTH_LONG).show(); }
}

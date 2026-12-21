package com.akari.faceattendance;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

public class SettingsActivity extends Activity {
    private Prefs prefs;
    private EditText server, kioskKey, deviceName, pin;
    private RadioGroup mode;
    private CheckBox autostart, lockApp;
    private View kioskBox;
    private TextView certInfo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        prefs = new Prefs(this);

        server = findViewById(R.id.server);
        kioskKey = findViewById(R.id.kiosk_key);
        deviceName = findViewById(R.id.device_name);
        pin = findViewById(R.id.pin);
        mode = findViewById(R.id.mode);
        autostart = findViewById(R.id.autostart);
        lockApp = findViewById(R.id.lock_app);
        kioskBox = findViewById(R.id.kiosk_box);
        certInfo = findViewById(R.id.cert_info);

        // keep the form a comfortable width on big tablets
        View card = findViewById(R.id.card);
        float dp = getResources().getDisplayMetrics().density;
        int screenDp = (int) (getResources().getDisplayMetrics().widthPixels / dp);
        if (screenDp > 720) {
            ViewGroup.LayoutParams lp = card.getLayoutParams();
            lp.width = (int) (640 * dp);
            card.setLayoutParams(lp);
            View header = ((LinearLayout) card.getParent()).getChildAt(0);
            ViewGroup.LayoutParams hp = header.getLayoutParams();
            hp.width = (int) (640 * dp);
            header.setLayoutParams(hp);
        }

        try {
            String v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            ((TextView) findViewById(R.id.version)).setText("App settings · version " + v);
        } catch (Exception ignored) {
        }

        server.setText(prefs.server());
        kioskKey.setText(prefs.kioskKey());
        deviceName.setText(prefs.isConfigured() ? prefs.deviceName() : "");
        pin.setText(prefs.isConfigured() ? prefs.pin() : "");
        mode.check(prefs.isKiosk() ? R.id.mode_kiosk : R.id.mode_admin);
        autostart.setChecked(prefs.autostart());
        lockApp.setChecked(prefs.lockApp());
        updateKioskBox();
        updateCertInfo();
        mode.setOnCheckedChangeListener((g, id) -> updateKioskBox());

        ((Button) findViewById(R.id.save)).setOnClickListener(v -> save());

        findViewById(R.id.overlay_perm).setOnClickListener(v -> {
            if (Settings.canDrawOverlays(this)) {
                toast("Naka-allow na.");
                return;
            }
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        });

        findViewById(R.id.forget_cert).setOnClickListener(v -> {
            prefs.setTrustedCert("");
            updateCertInfo();
            toast("Nakalimutan na. Tatanungin ulit sa susunod na connect.");
        });

        findViewById(R.id.clear_login).setOnClickListener(v -> new AlertDialog.Builder(this)
            .setTitle("I-clear ang login at cookies?")
            .setMessage("Mala-logout ang admin account at kailangang i-setup ulit ang kiosk key (automatic ito kapag binuksan ang kiosk).")
            .setPositiveButton("I-clear", (d, w) -> {
                CookieManager.getInstance().removeAllCookies(null);
                CookieManager.getInstance().flush();
                WebStorage.getInstance().deleteAllData();
                toast("Na-clear na.");
            })
            .setNegativeButton("Kanselahin", null)
            .show());
    }

    private void updateKioskBox() {
        kioskBox.setVisibility(mode.getCheckedRadioButtonId() == R.id.mode_kiosk ? View.VISIBLE : View.GONE);
    }

    private void updateCertInfo() {
        String fp = prefs.trustedCert();
        certInfo.setText(fp.isEmpty()
            ? "Trusted server certificate: wala pa (itatanong sa unang connect)."
            : "Trusted server certificate (SHA-256):\n" + fp);
    }

    private void save() {
        String s = Prefs.normalizeServer(server.getText().toString());
        String p = pin.getText().toString().trim();
        boolean kiosk = mode.getCheckedRadioButtonId() == R.id.mode_kiosk;
        if (s.isEmpty()) { server.setError("Ilagay ang IP:port ng server"); return; }
        if (p.isEmpty()) p = "1234";
        if (p.length() < 4) { pin.setError("4–8 digits"); return; }
        if (kiosk && kioskKey.getText().toString().trim().isEmpty()) {
            kioskKey.setError("Kailangan sa Kiosk mode");
            return;
        }
        // a different server means a different certificate
        if (!s.equals(prefs.server())) prefs.setTrustedCert("");

        prefs.save(s, kiosk ? Prefs.MODE_KIOSK : Prefs.MODE_ADMIN, kioskKey.getText().toString(),
            deviceName.getText().toString(), p, autostart.isChecked(), kiosk && lockApp.isChecked());

        if (autostart.isChecked() && !Settings.canDrawOverlays(this)) {
            toast("Tip: pindutin ang \"Payagan ang auto-start\" para gumana ito sa Android 10+.");
        }
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        i.putExtra(MainActivity.EXTRA_RELOAD, true);
        startActivity(i);
        finish();
    }

    @Override
    public void onBackPressed() {
        if (prefs.isConfigured()) {
            super.onBackPressed();
        } else {
            toast("Ilagay muna ang server address.");
        }
    }

    private void toast(String msg) { Toast.makeText(this, msg, Toast.LENGTH_LONG).show(); }
}

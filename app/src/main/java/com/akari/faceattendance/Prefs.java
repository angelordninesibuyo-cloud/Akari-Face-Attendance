package com.akari.faceattendance;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

/** App settings stored on the tablet. */
public final class Prefs {
    public static final String MODE_KIOSK = "kiosk";
    public static final String MODE_ADMIN = "admin";

    private final SharedPreferences sp;

    public Prefs(Context ctx) {
        sp = ctx.getSharedPreferences("akari_face", Context.MODE_PRIVATE);
    }

    public boolean isConfigured() { return !server().isEmpty(); }

    /** "10.1.2.237:8443" (no scheme, no slash). */
    public String server() { return sp.getString("server", ""); }
    public String mode() { return sp.getString("mode", MODE_KIOSK); }
    public String kioskKey() { return sp.getString("kiosk_key", ""); }
    public String deviceName() { return sp.getString("device_name", "Kiosk-Tablet"); }
    public String pin() { return sp.getString("pin", "1234"); }
    public boolean autostart() { return sp.getBoolean("autostart", false); }
    public boolean lockApp() { return sp.getBoolean("lock_app", false); }
    public String trustedCert() { return sp.getString("trusted_cert", ""); }

    public void save(String server, String mode, String key, String device, String pin, boolean autostart, boolean lock) {
        sp.edit()
            .putString("server", normalizeServer(server))
            .putString("mode", mode)
            .putString("kiosk_key", key.trim())
            .putString("device_name", device.trim().isEmpty() ? "Kiosk-Tablet" : device.trim())
            .putString("pin", pin)
            .putBoolean("autostart", autostart)
            .putBoolean("lock_app", lock)
            .apply();
    }

    public void setTrustedCert(String sha256) { sp.edit().putString("trusted_cert", sha256).apply(); }

    public boolean isKiosk() { return MODE_KIOSK.equals(mode()); }

    public String baseUrl() { return "https://" + server(); }

    /** Host without port, used to check that pages belong to our server. */
    public String host() {
        Uri u = Uri.parse(baseUrl());
        return u.getHost() == null ? "" : u.getHost();
    }

    public String startUrl() {
        if (isKiosk()) {
            Uri.Builder b = Uri.parse(baseUrl() + "/kiosk.php").buildUpon();
            if (!kioskKey().isEmpty()) b.appendQueryParameter("key", kioskKey());
            b.appendQueryParameter("name", deviceName());
            return b.build().toString();
        }
        return baseUrl() + "/admin/dashboard.php";
    }

    /** Accepts "https://10.1.2.237:8443/", "10.1.2.237:8443", "10.1.2.237" (adds :8443). */
    public static String normalizeServer(String in) {
        String s = in.trim();
        s = s.replaceFirst("(?i)^https?://", "");
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        if (!s.isEmpty() && !s.contains(":")) s = s + ":8443";
        return s;
    }
}

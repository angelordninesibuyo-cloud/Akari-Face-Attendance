package com.akari.faceattendance;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Opens the app after the tablet restarts (if enabled in Settings). */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        Prefs prefs = new Prefs(context);
        if (!prefs.autostart() || !prefs.isConfigured()) return;
        Intent open = new Intent(context, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            // Android 10+ allows this only when "Display over other apps" is granted (see Settings screen)
            context.startActivity(open);
        } catch (Exception ignored) {
        }
    }
}

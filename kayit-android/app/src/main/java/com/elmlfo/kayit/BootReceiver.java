package com.elmlfo.kayit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Telefon açılınca, ayar açıksa kayda otomatik başlar. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        if (Prefs.onBoot(c)) {
            try { RecorderService.start(c); } catch (Exception ignored) {}
        }
    }
}

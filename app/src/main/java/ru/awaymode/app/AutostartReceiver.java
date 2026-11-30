package ru.awaymode.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restarts monitoring after a reboot or an app update, if it was enabled. */
public class AutostartReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        boolean updated = Intent.ACTION_MY_PACKAGE_REPLACED.equals(action);
        boolean booted = Intent.ACTION_BOOT_COMPLETED.equals(action);
        if (!updated && !booted) return;

        if (updated) {
            Updater.clearDownloads(context);
            EventLog.add(context, "Приложение обновлено до " + BuildConfig.VERSION_NAME);
        }
        if (!Store.prefs(context).getBoolean(Store.AUTO, false)) return;
        try {
            WifiMonitorService.start(context, true);
            EventLog.add(context, booted ? "Мониторинг запущен после перезагрузки" : "Мониторинг возобновлён после обновления");
        } catch (RuntimeException e) {
            EventLog.add(context, "Не удалось запустить мониторинг: " + e.getClass().getSimpleName());
        }
    }
}

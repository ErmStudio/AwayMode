package ru.awaymode.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

/** Receives the result of an in-app update installation. */
public class InstallStatusReceiver extends BroadcastReceiver {
    static final String ACTION = "ru.awaymode.app.INSTALL_STATUS";

    @Override public void onReceive(Context context, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirmation = Build.VERSION.SDK_INT >= 33
                    ? intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                    : legacyIntentExtra(intent);
            if (confirmation != null) {
                confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(confirmation);
                EventLog.add(context, "Обновление: ждём подтверждения установки");
            } else {
                EventLog.add(context, "Обновление: Android не показал окно подтверждения");
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            EventLog.add(context, "Обновление установлено");
        } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
            EventLog.add(context, "Обновление: установка отменена");
        } else {
            EventLog.add(context, "Обновление не установлено (код " + status + ")" + (message == null ? "" : ": " + message));
        }
    }

    @SuppressWarnings("deprecation")
    private static Intent legacyIntentExtra(Intent intent) {
        return intent.getParcelableExtra(Intent.EXTRA_INTENT);
    }
}

package ru.awaymode.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * Foreground service: watches network changes, applies the user's rules and asks the VPN app
 * to connect or disconnect. Each distinct situation is handled once (see LAST_DECISION), so the
 * user can still toggle the VPN manually without the app fighting back.
 */
public class WifiMonitorService extends Service {
    static final String EXTRA_FORCE = "force_network_evaluation";
    static final String EXTRA_OPEN_PAGE = "open_page";

    private static final String CHANNEL_STATUS = "awaymode_monitor";
    private static final String CHANNEL_ACTIONS = "awaymode_actions";
    private static final int ID_STATUS = 42;
    private static final int ID_PROMPT = 43;
    private static final int ID_UPDATE = 44;
    private static final long SETTLE_MS = 3000;
    private static final long VERIFY_MS = 15000;
    private static final long UPDATE_CHECK_MS = 12L * 60 * 60 * 1000;

    static volatile boolean running;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private NetworkWatcher watcher;
    private boolean evaluationPending;
    private String statusLine = "Определяем сеть…";
    private String ruleLine = "";

    private final Runnable evaluate = this::evaluate;
    private final Runnable checkUpdates = this::checkUpdates;
    private Runnable verify;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefsListener = (shared, key) -> {
        if (Store.NO_VPN.equals(key) || Store.WITH_VPN.equals(key)
                || Store.UNKNOWN_WIFI_CONNECT.equals(key) || Store.MOBILE_CONNECT.equals(key)) {
            schedule(500);
        }
    };

    static void start(Context context, boolean force) {
        Intent intent = new Intent(context, WifiMonitorService.class).putExtra(EXTRA_FORCE, force);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
        else context.startService(intent);
    }

    static void stop(Context context) {
        context.stopService(new Intent(context, WifiMonitorService.class));
    }

    @Override public void onCreate() {
        super.onCreate();
        prefs = Store.prefs(this);
        createChannels();
        enterForeground(buildStatusNotification());
        running = true;
        prefs.registerOnSharedPreferenceChangeListener(prefsListener);
        watcher = new NetworkWatcher(this, () -> schedule(SETTLE_MS));
        if (!watcher.start()) EventLog.add(this, "Android не дал подписаться на изменения сети");
        EventLog.add(this, "Мониторинг запущен (v" + BuildConfig.VERSION_NAME + ")");
        schedule(1000);
        handler.postDelayed(checkUpdates, 60_000);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getBooleanExtra(EXTRA_FORCE, false)) {
            prefs.edit().remove(Store.LAST_DECISION).apply();
            schedule(500);
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        if (watcher != null) watcher.stop();
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(prefsListener);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(ID_PROMPT);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    /** Coalesces bursts of network events: the first event starts the timer, later ones don't push it back. */
    private void schedule(long delayMs) {
        if (evaluationPending) return;
        evaluationPending = true;
        handler.postDelayed(evaluate, delayMs);
    }

    private void evaluate() {
        evaluationPending = false;
        NetworkProbe.Snapshot now = NetworkProbe.read(this, watcher == null ? null : watcher.knownSsid());
        NetworkRuleDecision decision = NetworkRuleDecision.evaluate(now.transport, now.ssid,
                Store.set(prefs, Store.NO_VPN), Store.set(prefs, Store.WITH_VPN),
                Store.unknownWifiConnects(prefs), Store.mobileConnects(prefs));

        statusLine = now.describe() + " · VPN " + (now.vpnActive ? "включён" : "выключен");
        ruleLine = decision.reason;

        if (decision.key.equals(prefs.getString(Store.LAST_DECISION, ""))) {
            updateStatusNotification();
            return;
        }
        prefs.edit().putString(Store.LAST_DECISION, decision.key).apply();
        EventLog.add(this, now.describe() + ": " + decision.reason);
        cancelVerify();

        if (decision.connect == null) {
            cancelPrompt();
        } else if (Store.checkVpnState(prefs) && now.vpnActive == decision.connect) {
            cancelPrompt();
            String text = decision.connect ? "VPN уже включён" : "VPN уже выключен";
            EventLog.add(this, text + " — команда не нужна");
            Store.recordAction(prefs, text);
        } else {
            sendVpnCommand(decision.connect, decision.reason);
        }
        updateStatusNotification();
    }

    private void sendVpnCommand(boolean connect, String reason) {
        String uri = connect ? Store.connectUri(prefs) : Store.disconnectUri(prefs);
        String verb = connect ? "Включение VPN" : "Выключение VPN";
        if (!Health.backgroundLaunch(this)) {
            EventLog.add(this, verb + ": нет разрешения «Поверх других окон», прошу нажать уведомление");
            Store.recordAction(prefs, verb + ": ждёт нажатия на уведомление");
            showPrompt(connect, reason);
            return;
        }
        try {
            startActivity(vpnIntent(uri));
            EventLog.add(this, verb + ": открыл " + uri);
            Store.recordAction(prefs, verb + ": команда отправлена");
            if (Store.checkVpnState(prefs)) scheduleVerify(connect, reason);
        } catch (ActivityNotFoundException e) {
            EventLog.add(this, verb + ": нет приложения для " + uri + " — проверь VPN-приложение и команды в «Ещё»");
            Store.recordAction(prefs, verb + ": VPN-приложение не найдено");
        } catch (RuntimeException e) {
            EventLog.add(this, verb + ": Android заблокировал запуск (" + e.getClass().getSimpleName() + ")");
            Store.recordAction(prefs, verb + ": ждёт нажатия на уведомление");
            showPrompt(connect, reason);
        }
    }

    /** Some firmwares (MIUI) silently drop background launches; check the result and fall back to a prompt. */
    private void scheduleVerify(boolean connect, String reason) {
        verify = () -> {
            verify = null;
            NetworkProbe.Snapshot now = NetworkProbe.read(this, watcher == null ? null : watcher.knownSsid());
            if (now.vpnActive == connect) {
                Store.recordAction(prefs, connect ? "VPN включён" : "VPN выключен");
                EventLog.add(this, connect ? "Проверка: VPN включился" : "Проверка: VPN выключился");
                cancelPrompt();
            } else {
                EventLog.add(this, "Проверка: VPN не переключился за " + VERIFY_MS / 1000 + " с — прошу нажать уведомление");
                Store.recordAction(prefs, (connect ? "Включение" : "Выключение") + " VPN не подтвердилось");
                showPrompt(connect, reason);
            }
            statusLine = now.describe() + " · VPN " + (now.vpnActive ? "включён" : "выключен");
            updateStatusNotification();
        };
        handler.postDelayed(verify, VERIFY_MS);
    }

    private void cancelVerify() {
        if (verify != null) handler.removeCallbacks(verify);
        verify = null;
    }

    private void checkUpdates() {
        handler.postDelayed(checkUpdates, UPDATE_CHECK_MS);
        new Thread(() -> {
            try {
                Updater.Release release = Updater.fetchLatest();
                prefs.edit().putString(Store.UPDATE_TAG, release.tag)
                        .putLong(Store.UPDATE_CHECKED_AT, System.currentTimeMillis()).apply();
                if (Updater.isNewer(release.tag) && !release.tag.equals(prefs.getString(Store.UPDATE_NOTIFIED_TAG, ""))) {
                    prefs.edit().putString(Store.UPDATE_NOTIFIED_TAG, release.tag).apply();
                    EventLog.add(this, "Доступно обновление " + release.tag);
                    handler.post(() -> showUpdateNotification(release.tag));
                }
            } catch (Exception ignored) {
                // Offline or GitHub unavailable: try again on the next cycle.
            }
        }, "AwayMode-update-check").start();
    }

    // ---- Notifications ----

    private void createChannels() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel status = new NotificationChannel(CHANNEL_STATUS, "Мониторинг сети", NotificationManager.IMPORTANCE_LOW);
        status.setDescription("Постоянное уведомление о текущей сети и правиле");
        status.setShowBadge(false);
        nm.createNotificationChannel(status);
        NotificationChannel actions = new NotificationChannel(CHANNEL_ACTIONS, "Нужно действие", NotificationManager.IMPORTANCE_HIGH);
        actions.setDescription("Просьба переключить VPN, когда Android не дал сделать это автоматически, и обновления");
        nm.createNotificationChannel(actions);
    }

    private void enterForeground(Notification notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            int special = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
            if (Health.fineLocation(this)) {
                try {
                    // The location type keeps Wi-Fi names readable while the app is in the background.
                    startForeground(ID_STATUS, notification, special | ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
                    return;
                } catch (RuntimeException notEligible) {
                    // Started from the background without "Allow all the time": fall back.
                }
            }
            startForeground(ID_STATUS, notification, special);
        } else {
            startForeground(ID_STATUS, notification);
        }
    }

    private Notification buildStatusNotification() {
        Notification.Builder b = builder(CHANNEL_STATUS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(statusLine)
                .setContentText(ruleLine.isEmpty() ? "AwayMode следит за сетью" : ruleLine)
                .setContentIntent(openApp(0))
                .setOngoing(true)
                .setShowWhen(false)
                .addAction(new Notification.Action.Builder(null, "VPN вкл", vpnPending(true)).build())
                .addAction(new Notification.Action.Builder(null, "VPN выкл", vpnPending(false)).build());
        return b.build();
    }

    private void updateStatusNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(ID_STATUS, buildStatusNotification());
    }

    private void showPrompt(boolean connect, String reason) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        Notification n = builder(CHANNEL_ACTIONS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(connect ? "Нажмите, чтобы включить VPN" : "Нажмите, чтобы выключить VPN")
                .setContentText(reason)
                .setContentIntent(vpnPending(connect))
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .build();
        nm.notify(ID_PROMPT, n);
    }

    private void cancelPrompt() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(ID_PROMPT);
    }

    private void showUpdateNotification(String tag) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        Notification n = builder(CHANNEL_ACTIONS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Доступна версия " + tag)
                .setContentText("Нажмите, чтобы обновить AwayMode")
                .setContentIntent(openApp(3))
                .setAutoCancel(true)
                .build();
        nm.notify(ID_UPDATE, n);
    }

    @SuppressWarnings("deprecation")
    private Notification.Builder builder(String channel) {
        return Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, channel) : new Notification.Builder(this);
    }

    private PendingIntent openApp(int page) {
        Intent intent = new Intent(this, MainActivity.class)
                .putExtra(EXTRA_OPEN_PAGE, page)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this, 100 + page, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private PendingIntent vpnPending(boolean connect) {
        String uri = connect ? Store.connectUri(prefs) : Store.disconnectUri(prefs);
        return PendingIntent.getActivity(this, connect ? 1 : 2, vpnIntent(uri),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static Intent vpnIntent(String uri) {
        return new Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
}

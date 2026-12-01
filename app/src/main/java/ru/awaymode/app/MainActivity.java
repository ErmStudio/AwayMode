package ru.awaymode.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends Activity {
    private static final int PAGE_STATUS = 0, PAGE_NETWORKS = 1, PAGE_LOG = 2, PAGE_MORE = 3;
    private static final String[] PAGE_TITLES = {"Статус", "Сети", "Журнал", "Ещё"};
    private static final int REQ_LOCATION = 101, REQ_BACKGROUND_LOCATION = 102, REQ_NOTIFICATIONS = 103;
    private static final String ASKED_PREFIX = "asked_permission_";
    private static final long AUTO_UPDATE_CHECK_MS = 6L * 60 * 60 * 1000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private Ui ui;
    private final LinearLayout[] pages = new LinearLayout[4];
    private final ScrollView[] scrolls = new ScrollView[4];
    private final TextView[] navItems = new TextView[4];
    private int currentPage = PAGE_STATUS;
    private boolean darkTheme;
    private NetworkWatcher watcher;
    private boolean refreshPending;

    // Update state (survives page re-renders, not process death).
    private boolean updateBusy;
    private int updateProgress = -1;
    private String updateStatus;
    private Updater.Release latestRelease;
    private Updater.Release installAfterPermission;
    private TextView updateStatusView, updateButton;
    private ProgressBar updateProgressBar;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefsListener = (shared, key) -> {
        if (currentPage != PAGE_MORE) scheduleRefresh(150);
    };

    // ---- Lifecycle ----

    @Override protected void onCreate(Bundle state) {
        prefs = Store.prefs(this);
        darkTheme = prefs.getBoolean(Store.THEME_DARK, false);
        setTheme(darkTheme ? R.style.AppTheme_Dark : R.style.AppTheme);
        Ui.applyTheme(darkTheme);
        super.onCreate(state);
        ui = new Ui(this);
        buildShell();
        int startPage = state != null ? state.getInt("page", PAGE_STATUS) : pageFromIntent(getIntent(), PAGE_STATUS);
        showPage(startPage >= 0 && startPage < pages.length ? startPage : PAGE_STATUS);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("page", currentPage);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        showPage(pageFromIntent(intent, currentPage));
    }

    @Override protected void onStart() {
        super.onStart();
        prefs.registerOnSharedPreferenceChangeListener(prefsListener);
        watcher = new NetworkWatcher(this, () -> { if (currentPage == PAGE_STATUS) scheduleRefresh(400); });
        watcher.start();
    }

    @Override protected void onStop() {
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener);
        if (watcher != null) watcher.stop();
        watcher = null;
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        if (prefs.getBoolean(Store.AUTO, false) && !WifiMonitorService.running) {
            try {
                WifiMonitorService.start(this, false);
                handler.postDelayed(this::refreshCurrentPage, 800);
            } catch (RuntimeException e) {
                EventLog.add(this, "Не удалось запустить мониторинг: " + e.getClass().getSimpleName());
            }
        }
        if (installAfterPermission != null && canInstallPackages()) {
            Updater.Release release = installAfterPermission;
            installAfterPermission = null;
            downloadAndInstall(release);
        }
        if (System.currentTimeMillis() - prefs.getLong(Store.UPDATE_CHECKED_AT, 0) > AUTO_UPDATE_CHECK_MS) {
            checkForUpdates(true, false);
        }
        refreshCurrentPage();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_LOCATION && Health.fineLocation(this) && WifiMonitorService.running) {
            WifiMonitorService.start(this, true); // re-read the Wi-Fi name now that we may
        }
        refreshCurrentPage();
    }

    private int pageFromIntent(Intent intent, int fallback) {
        int page = intent == null ? -1 : intent.getIntExtra(WifiMonitorService.EXTRA_OPEN_PAGE, -1);
        return page >= 0 && page < pages.length ? page : fallback;
    }

    // ---- Shell and navigation ----

    private void buildShell() {
        LinearLayout shell = ui.column();
        shell.setBackgroundColor(Ui.CARD);
        applyInsets(shell);

        LinearLayout header = ui.row();
        header.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        logo.setContentDescription("AwayMode");
        header.addView(logo, new LinearLayout.LayoutParams(ui.dp(34), ui.dp(34)));
        TextView name = ui.text("AwayMode", 18, Ui.TEXT, true);
        header.addView(name, ui.weight(10));
        header.addView(ui.chip("v" + BuildConfig.VERSION_NAME, Ui.NEUTRAL_BG, Ui.MUTED));
        ImageView themeToggle = new ImageView(this);
        themeToggle.setImageResource(darkTheme ? R.drawable.ic_sun : R.drawable.ic_moon);
        themeToggle.setColorFilter(Ui.TEXT);
        themeToggle.setContentDescription(darkTheme ? "Светлая тема" : "Тёмная тема");
        themeToggle.setPadding(ui.dp(9), ui.dp(9), ui.dp(9), ui.dp(9));
        themeToggle.setClickable(true);
        themeToggle.setFocusable(true);
        themeToggle.setOnClickListener(v -> toggleTheme());
        LinearLayout.LayoutParams themep = new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40));
        themep.leftMargin = ui.dp(6);
        header.addView(themeToggle, themep);
        shell.addView(header, ui.full());

        FrameLayout host = new FrameLayout(this);
        host.setBackgroundColor(Ui.BG);
        for (int i = 0; i < pages.length; i++) {
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            LinearLayout page = ui.column();
            page.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(24));
            scroll.addView(page);
            host.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            scrolls[i] = scroll;
            pages[i] = page;
        }
        shell.addView(host, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        shell.addView(ui.divider(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ui.dp(1) / 2)));
        LinearLayout nav = ui.row();
        nav.setPadding(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(6));
        for (int i = 0; i < PAGE_TITLES.length; i++) {
            final int page = i;
            TextView item = ui.text(PAGE_TITLES[i], 13, Ui.MUTED, true);
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, ui.dp(10), 0, ui.dp(10));
            item.setClickable(true);
            item.setOnClickListener(v -> showPage(page));
            LinearLayout.LayoutParams p = ui.weight(0);
            p.leftMargin = ui.dp(3);
            p.rightMargin = ui.dp(3);
            nav.addView(item, p);
            navItems[i] = item;
        }
        shell.addView(nav, ui.full());

        setContentView(shell);
        configureSystemBars();
    }

    private void showPage(int page) {
        currentPage = page;
        for (int i = 0; i < pages.length; i++) {
            boolean active = i == page;
            scrolls[i].setVisibility(active ? View.VISIBLE : View.GONE);
            navItems[i].setTextColor(active ? Ui.TEXT : Ui.MUTED);
            navItems[i].setBackground(active ? ui.rounded(Ui.NEUTRAL_BG, 12, 0) : null);
        }
        refreshCurrentPage();
    }

    private void scheduleRefresh(long delayMs) {
        if (refreshPending) return;
        refreshPending = true;
        handler.postDelayed(() -> { refreshPending = false; refreshCurrentPage(); }, delayMs);
    }

    private void refreshCurrentPage() {
        if (isFinishing() || isDestroyed()) return;
        switch (currentPage) {
            case PAGE_STATUS: renderStatus(); break;
            case PAGE_NETWORKS: renderNetworks(); break;
            case PAGE_LOG: renderLog(); break;
            default: renderMore(); break;
        }
    }

    private void applyInsets(View view) {
        view.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom, left, right;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                top = bars.top; bottom = bars.bottom; left = bars.left; right = bars.right;
            } else {
                top = insets.getSystemWindowInsetTop(); bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft(); right = insets.getSystemWindowInsetRight();
            }
            v.setPadding(left, top, right, bottom);
            return insets;
        });
    }

    @SuppressWarnings("deprecation")
    private void configureSystemBars() {
        int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) c.setSystemBarsAppearance(darkTheme ? 0 : light, light);
        } else {
            getWindow().getDecorView().setSystemUiVisibility(darkTheme ? 0
                    : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    private void toggleTheme() {
        darkTheme = !darkTheme;
        prefs.edit().putBoolean(Store.THEME_DARK, darkTheme).apply();
        recreate();
    }

    // ---- Status page ----

    private void renderStatus() {
        LinearLayout p = pages[PAGE_STATUS];
        p.removeAllViews();
        p.addView(ui.title("Статус"));

        boolean enabled = prefs.getBoolean(Store.AUTO, false);
        boolean running = WifiMonitorService.running;
        int fill = !enabled ? Ui.CARD : running ? Ui.GREEN_BG : Ui.AMBER_BG;
        int fg = !enabled ? Ui.TEXT : running ? Ui.GREEN : Ui.AMBER;
        LinearLayout hero = enabled ? ui.card(fill) : ui.card();
        LinearLayout heroRow = ui.row();
        LinearLayout heroText = ui.column();
        heroText.addView(ui.text(!enabled ? "Автопереключение выключено" : running ? "Автопереключение работает" : "Запускается…", 18, fg, true));
        TextView heroHint = ui.text(!enabled ? "Включи, и VPN будет переключаться сам при смене сети"
                : running ? "Следит за сетью в фоне, даже когда приложение закрыто"
                : "Служба мониторинга ещё не ответила", 13, Ui.MUTED, false);
        heroText.addView(heroHint, ui.full(4, 0));
        heroRow.addView(heroText, ui.weight(0));
        Switch toggle = new Switch(this);
        toggle.setChecked(enabled);
        toggle.setOnCheckedChangeListener((v, checked) -> setAutomation(checked));
        heroRow.addView(toggle);
        hero.addView(heroRow);
        hero.setOnClickListener(v -> toggle.toggle());
        p.addView(hero, ui.full(0, 4));

        // Current situation
        NetworkProbe.Snapshot now = NetworkProbe.read(this, watcher == null ? null : watcher.knownSsid());
        NetworkRuleDecision decision = NetworkRuleDecision.evaluate(now.transport, now.ssid,
                Store.set(prefs, Store.NO_VPN), Store.set(prefs, Store.WITH_VPN),
                Store.unknownWifiConnects(prefs), Store.mobileConnects(prefs));
        p.addView(ui.sectionLabel("Сейчас"));
        LinearLayout current = ui.card();
        addKeyValue(current, "Сеть", now.describe(), Ui.TEXT);
        addKeyValue(current, "По правилу", decision.connect == null ? "VPN не трогаем"
                : decision.connect ? "Включить VPN" : "Выключить VPN",
                decision.connect == null ? Ui.MUTED : decision.connect ? Ui.BLUE : Ui.GREEN);
        addKeyValue(current, "VPN сейчас", now.vpnActive ? "Включён" : "Выключен", now.vpnActive ? Ui.BLUE : Ui.MUTED);
        String lastAction = prefs.getString(Store.LAST_ACTION, "");
        if (!lastAction.isEmpty()) {
            addKeyValue(current, "Последнее действие",
                    lastAction + " · " + formatTime(prefs.getLong(Store.LAST_ACTION_AT, 0)), Ui.TEXT);
        }
        if (now.transport == NetworkRuleDecision.Transport.WIFI && now.ssid == null) {
            TextView hidden = ui.text("Android не сообщает имя Wi-Fi сети. Проверь пункты ниже: доступ к местоположению и геолокацию.", 13, Ui.AMBER, false);
            current.addView(hidden, ui.full(10, 0));
        }
        if (now.ssid != null && !Store.networks(prefs).contains(now.ssid)) {
            TextView add = ui.primary("Задать правило для «" + now.ssid + "»");
            add.setOnClickListener(v -> chooseRule(now.ssid));
            current.addView(add, ui.full(12, 0));
        }
        if (enabled) {
            TextView reapply = ui.secondary("Применить правило ещё раз");
            reapply.setOnClickListener(v -> {
                WifiMonitorService.start(this, true);
                toast("Проверяю сеть заново");
            });
            current.addView(reapply, ui.full(8, 0));
        }
        p.addView(current, ui.full());

        // Update banner
        String tag = prefs.getString(Store.UPDATE_TAG, "");
        if (Updater.isNewer(tag)) {
            LinearLayout banner = ui.card(Ui.BLUE_BG);
            LinearLayout r = ui.row();
            r.addView(ui.text("Доступна версия " + tag, 15, Ui.BLUE, true), ui.weight(0));
            TextView go = ui.button("Обновить", Ui.BLUE_SOLID, 0xFFFFFFFF);
            go.setOnClickListener(v -> { showPage(PAGE_MORE); onUpdateButton(); });
            r.addView(go);
            banner.addView(r);
            p.addView(banner, ui.full(12, 0));
        }

        // Setup checklist
        List<Issue> issues = collectIssues();
        p.addView(ui.sectionLabel(issues.isEmpty() ? "Готовность" : "Нужно настроить · " + issues.size()));
        LinearLayout checklist = ui.card();
        if (issues.isEmpty()) {
            checklist.addView(ui.text("✓  Все разрешения выданы", 15, Ui.GREEN, true));
        } else {
            for (int i = 0; i < issues.size(); i++) {
                if (i > 0) checklist.addView(ui.divider(), dividerParams());
                checklist.addView(issueRow(issues.get(i)));
            }
        }
        p.addView(checklist, ui.full());

        if (Health.isXiaomi()) {
            p.addView(ui.sectionLabel("Xiaomi / Redmi / POCO"));
            LinearLayout tip = ui.card(Ui.AMBER_BG);
            tip.addView(ui.text("MIUI/HyperOS дополнительно блокирует фон. В разрешениях AwayMode включи «Автозапуск» и «Отображать всплывающие окна, когда приложение работает в фоне».", 13, Ui.AMBER, false));
            TextView open = ui.button("Открыть разрешения", 0x33FFFFFF, Ui.AMBER);
            open.setOnClickListener(v -> openXiaomiPermissions());
            tip.addView(open, ui.full(10, 0));
            p.addView(tip, ui.full());
        }
    }

    private void addKeyValue(LinearLayout parent, String key, String value, int valueColor) {
        LinearLayout r = ui.row();
        r.setGravity(Gravity.TOP);
        r.setPadding(0, ui.dp(5), 0, ui.dp(5));
        r.addView(ui.text(key, 14, Ui.MUTED, false), new LinearLayout.LayoutParams(ui.dp(130), ViewGroup.LayoutParams.WRAP_CONTENT));
        r.addView(ui.text(value, 14, valueColor, true), ui.weight(8));
        parent.addView(r, ui.full());
    }

    private LinearLayout.LayoutParams dividerParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ui.dp(1)));
        p.topMargin = ui.dp(10);
        p.bottomMargin = ui.dp(10);
        return p;
    }

    private void setAutomation(boolean on) {
        prefs.edit().putBoolean(Store.AUTO, on).apply();
        if (on) {
            try {
                WifiMonitorService.start(this, true);
                EventLog.add(this, "Автопереключение включено");
            } catch (RuntimeException e) {
                EventLog.add(this, "Не удалось запустить мониторинг: " + e.getClass().getSimpleName());
                toast("Не удалось запустить мониторинг");
            }
            if (!Health.fineLocation(this)) requestLocation();
        } else {
            WifiMonitorService.stop(this);
            EventLog.add(this, "Автопереключение выключено");
        }
        refreshCurrentPage();
        handler.postDelayed(this::refreshCurrentPage, 900);
    }

    // ---- Setup checklist ----

    private static final class Issue {
        final String title, description, action;
        final Runnable fix;

        Issue(String title, String description, String action, Runnable fix) {
            this.title = title;
            this.description = description;
            this.action = action;
            this.fix = fix;
        }
    }

    private List<Issue> collectIssues() {
        List<Issue> list = new ArrayList<>();
        if (!Health.fineLocation(this)) {
            list.add(new Issue("Доступ к местоположению",
                    "Без него Android не сообщает имя Wi-Fi сети. Координаты никуда не передаются.",
                    "Разрешить", this::requestLocation));
        } else if (!Health.backgroundLocation(this)) {
            list.add(new Issue("Местоположение «в любом режиме»",
                    "Чтобы имя сети определялось, когда приложение свёрнуто.",
                    "Разрешить", this::requestBackgroundLocation));
        }
        if (!Health.locationEnabled(this)) {
            list.add(new Issue("Геолокация выключена",
                    "Пока геолокация выключена, Android скрывает имя Wi-Fi.",
                    "Включить", () -> open(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))));
        }
        if (!Health.backgroundLaunch(this)) {
            list.add(new Issue("«Поверх других окон»",
                    "Без этого Android не даст открыть VPN-приложение из фона — придётся нажимать на уведомление.",
                    "Разрешить", () -> open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())))));
        }
        if (!Health.notifications(this)) {
            list.add(new Issue("Уведомления",
                    "В уведомлении видно текущее правило и есть кнопки ручного переключения VPN.",
                    "Разрешить", this::requestNotifications));
        }
        if (!Health.batteryUnrestricted(this)) {
            list.add(new Issue("Без ограничений батареи",
                    "Иначе Android может остановить мониторинг через какое-то время.",
                    "Настроить", this::requestBatteryExemption));
        }
        return list;
    }

    private View issueRow(Issue issue) {
        LinearLayout r = ui.row();
        LinearLayout text = ui.column();
        text.addView(ui.text(issue.title, 15, Ui.TEXT, true));
        text.addView(ui.text(issue.description, 13, Ui.MUTED, false), ui.full(2, 0));
        r.addView(text, ui.weight(0));
        TextView fix = ui.button(issue.action, Ui.PRIMARY_FILL, Ui.PRIMARY_TEXT);
        fix.setOnClickListener(v -> issue.fix.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = ui.dp(12);
        r.addView(fix, lp);
        return r;
    }

    private void requestLocation() {
        requestOrOpenSettings(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                REQ_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION);
    }

    private void requestBackgroundLocation() {
        if (Build.VERSION.SDK_INT < 29) return;
        new AlertDialog.Builder(this)
                .setTitle("Доступ в фоне")
                .setMessage("На следующем экране выбери «Разрешить в любом режиме». Это нужно только чтобы узнавать имя Wi-Fi сети, когда AwayMode свёрнут.")
                .setPositiveButton("Продолжить", (d, w) -> requestOrOpenSettings(
                        new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION},
                        REQ_BACKGROUND_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestOrOpenSettings(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS, Manifest.permission.POST_NOTIFICATIONS);
        } else {
            open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        }
    }

    /** After the user denied twice Android stops showing the dialog, so go to app settings instead. */
    private void requestOrOpenSettings(String[] permissions, int requestCode, String main) {
        boolean askedBefore = prefs.getBoolean(ASKED_PREFIX + main, false);
        if (askedBefore && !shouldShowRequestPermissionRationale(main)) {
            toast("Открой «Разрешения» и выдай доступ вручную");
            openAppDetails();
            return;
        }
        prefs.edit().putBoolean(ASKED_PREFIX + main, true).apply();
        requestPermissions(permissions, requestCode);
    }

    private void requestBatteryExemption() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException e) {
            open(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    private void openXiaomiPermissions() {
        Intent editor = new Intent("miui.intent.action.APP_PERM_EDITOR")
                .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
                .putExtra("extra_pkgname", getPackageName());
        Intent autostart = new Intent().setComponent(new ComponentName("com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"));
        for (Intent intent : new Intent[]{editor, autostart}) {
            try { startActivity(intent); return; } catch (RuntimeException ignored) {}
        }
        openAppDetails();
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            openAppDetails();
        }
    }

    private void openAppDetails() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException e) {
            toast("Не удалось открыть настройки");
        }
    }

    // ---- Networks page ----

    private void renderNetworks() {
        LinearLayout p = pages[PAGE_NETWORKS];
        p.removeAllViews();
        p.addView(ui.title("Сети"));

        p.addView(ui.sectionLabel("Правила по умолчанию"));
        LinearLayout defaults = ui.card();
        defaults.addView(ui.text("Незнакомые Wi-Fi сети", 15, Ui.TEXT, true));
        defaults.addView(ui.text("Любая сеть, которой нет в списке ниже", 13, Ui.MUTED, false), ui.full(2, 8));
        defaults.addView(defaultToggle(Store.UNKNOWN_WIFI_CONNECT, Store.unknownWifiConnects(prefs), "незнакомых Wi-Fi"));
        defaults.addView(ui.divider(), dividerParams());
        defaults.addView(ui.text("Мобильный интернет", 15, Ui.TEXT, true));
        defaults.addView(ui.text("Когда Wi-Fi отключён", 13, Ui.MUTED, false), ui.full(2, 8));
        defaults.addView(defaultToggle(Store.MOBILE_CONNECT, Store.mobileConnects(prefs), "мобильного интернета"));
        p.addView(defaults, ui.full());

        p.addView(ui.sectionLabel("Мои Wi-Fi сети"));
        LinearLayout actions = ui.row();
        TextView addCurrent = ui.primary("+ Текущая сеть");
        addCurrent.setOnClickListener(v -> addCurrentNetwork());
        actions.addView(addCurrent, ui.weight(0));
        TextView addManual = ui.secondary("+ По имени");
        addManual.setOnClickListener(v -> askForSsid());
        actions.addView(addManual, ui.weight(8));
        p.addView(actions, ui.full(0, 10));

        Set<String> networks = Store.networks(prefs);
        String connected = NetworkProbe.read(this, watcher == null ? null : watcher.knownSsid()).ssid;
        if (networks.isEmpty()) {
            TextView empty = ui.text("Список пуст. Подключись к домашнему Wi-Fi и нажми «Текущая сеть», "
                    + "или добавь сеть по точному имени. Android не даёт приложениям читать список сохранённых сетей.", 14, Ui.MUTED, false);
            empty.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), 0);
            p.addView(empty);
            return;
        }
        for (String ssid : networks) p.addView(networkCard(ssid, ssid.equals(connected)), ui.full(0, 8));
    }

    private View defaultToggle(String key, boolean connect, String what) {
        return ui.segmented(new String[]{"Включать VPN", "Не трогать"}, connect ? 0 : 1,
                new int[]{Ui.BLUE_BG, Ui.CARD}, new int[]{Ui.BLUE, Ui.TEXT}, index -> {
                    boolean value = index == 0;
                    prefs.edit().putBoolean(key, value).remove(Store.LAST_DECISION).apply();
                    EventLog.add(this, "Для " + what + ": " + (value ? "включать VPN" : "не трогать VPN"));
                    renderNetworks();
                });
    }

    private View networkCard(String ssid, boolean connected) {
        LinearLayout card = ui.card();
        LinearLayout head = ui.row();
        TextView name = ui.text(ssid, 16, Ui.TEXT, true);
        head.addView(name, ui.weight(0));
        if (connected) head.addView(ui.chip("подключено", Ui.GREEN_BG, Ui.GREEN));
        TextView remove = ui.link("Удалить", Ui.MUTED);
        remove.setOnClickListener(v -> confirmRemove(ssid));
        head.addView(remove);
        card.addView(head);

        Store.Rule rule = Store.rule(prefs, ssid);
        int selected = rule == Store.Rule.NO_VPN ? 0 : rule == Store.Rule.WITH_VPN ? 1 : -1;
        card.addView(ui.segmented(new String[]{"Без VPN", "С VPN"}, selected,
                new int[]{Ui.GREEN_BG, Ui.BLUE_BG}, new int[]{Ui.GREEN, Ui.BLUE},
                index -> { Store.setRule(this, ssid, index == 0 ? Store.Rule.NO_VPN : Store.Rule.WITH_VPN); renderNetworks(); }),
                ui.full(8, 0));
        if (rule == Store.Rule.UNSET) {
            card.addView(ui.text("Правило не выбрано — действует правило для незнакомых сетей", 12, Ui.AMBER, false), ui.full(6, 0));
        }
        return card;
    }

    private void addCurrentNetwork() {
        NetworkProbe.Snapshot now = NetworkProbe.read(this, watcher == null ? null : watcher.knownSsid());
        if (now.ssid != null) {
            chooseRule(now.ssid);
        } else if (now.transport == NetworkRuleDecision.Transport.WIFI) {
            new AlertDialog.Builder(this)
                    .setTitle("Имя сети скрыто")
                    .setMessage("Android не сообщает имя Wi-Fi без доступа к местоположению и включённой геолокации. Исправь это на вкладке «Статус» или добавь сеть по имени.")
                    .setPositiveButton("К статусу", (d, w) -> showPage(PAGE_STATUS))
                    .setNegativeButton("По имени", (d, w) -> askForSsid())
                    .show();
        } else {
            toast("Сейчас нет подключения к Wi-Fi");
        }
    }

    private void askForSsid() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Точное имя сети (SSID)");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0);
        box.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("Добавить сеть")
                .setMessage("Регистр букв и пробелы важны.")
                .setView(box)
                .setPositiveButton("Дальше", (d, w) -> {
                    String ssid = input.getText().toString().trim();
                    if (ssid.isEmpty()) toast("Имя сети пустое");
                    else chooseRule(ssid);
                })
                .setNegativeButton("Отмена", null)
                .show();
        input.requestFocus();
    }

    private void chooseRule(String ssid) {
        new AlertDialog.Builder(this)
                .setTitle("Сеть «" + ssid + "»")
                .setItems(new String[]{"Выключать VPN — доверенная сеть (дом, работа)", "Включать VPN"}, (d, which) -> {
                    Store.setRule(this, ssid, which == 0 ? Store.Rule.NO_VPN : Store.Rule.WITH_VPN);
                    toast("Сохранено");
                    refreshCurrentPage();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void confirmRemove(String ssid) {
        new AlertDialog.Builder(this)
                .setTitle("Удалить «" + ssid + "»?")
                .setMessage("К этой сети будет применяться правило для незнакомых сетей.")
                .setPositiveButton("Удалить", (d, w) -> { Store.removeNetwork(this, ssid); renderNetworks(); })
                .setNegativeButton("Отмена", null)
                .show();
    }

    // ---- Log page ----

    private void renderLog() {
        LinearLayout p = pages[PAGE_LOG];
        p.removeAllViews();
        p.addView(ui.title("Журнал"));
        LinearLayout actions = ui.row();
        TextView share = ui.primary("Поделиться");
        share.setOnClickListener(v -> confirmShareLog());
        actions.addView(share, ui.weight(0));
        TextView clear = ui.secondary("Очистить");
        clear.setOnClickListener(v -> confirmClearLog());
        actions.addView(clear, ui.weight(8));
        p.addView(actions, ui.full(0, 10));

        List<String> lines = EventLog.newestFirst(this);
        LinearLayout card = ui.card();
        if (lines.isEmpty()) {
            card.addView(ui.text("Пока пусто. Здесь появятся смены сети и отправленные VPN-команды.", 14, Ui.MUTED, false));
        } else {
            StringBuilder sb = new StringBuilder();
            for (String line : lines) {
                if (sb.length() > 0) sb.append("\n\n");
                sb.append(line);
            }
            TextView log = ui.text(sb.toString(), 12, Ui.TEXT, false);
            log.setTypeface(Typeface.MONOSPACE);
            log.setTextIsSelectable(true);
            card.addView(log);
        }
        p.addView(card, ui.full());
    }

    private void confirmShareLog() {
        new AlertDialog.Builder(this)
                .setTitle("Поделиться журналом?")
                .setMessage("В журнале есть время событий и имена Wi-Fi сетей. Дальше ты сам выберешь приложение и получателя.")
                .setPositiveButton("Продолжить", (d, w) -> shareLog())
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void shareLog() {
        StringBuilder report = new StringBuilder()
                .append("AwayMode ").append(BuildConfig.VERSION_NAME)
                .append("\nAndroid ").append(Build.VERSION.RELEASE).append(" · ")
                .append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append("\nМестоположение: ").append(Health.fineLocation(this) ? "да" : "нет")
                .append(", в фоне: ").append(Health.backgroundLocation(this) ? "да" : "нет")
                .append(", геолокация: ").append(Health.locationEnabled(this) ? "вкл" : "выкл")
                .append("\nПоверх окон: ").append(Health.backgroundLaunch(this) ? "да" : "нет")
                .append(", батарея без ограничений: ").append(Health.batteryUnrestricted(this) ? "да" : "нет")
                .append("\n\n");
        for (String line : EventLog.lines(this)) report.append(line).append('\n');
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "AwayMode — журнал")
                .putExtra(Intent.EXTRA_TEXT, report.toString());
        startActivity(Intent.createChooser(send, "Отправить журнал"));
    }

    private void confirmClearLog() {
        new AlertDialog.Builder(this)
                .setTitle("Очистить журнал?")
                .setPositiveButton("Очистить", (d, w) -> { EventLog.clear(this); renderLog(); })
                .setNegativeButton("Отмена", null)
                .show();
    }

    // ---- More page ----

    private void renderMore() {
        LinearLayout p = pages[PAGE_MORE];
        p.removeAllViews();
        p.addView(ui.title("Ещё"));

        p.addView(ui.sectionLabel("Обновления"));
        LinearLayout updates = ui.card();
        updates.addView(ui.text("Установлена версия " + BuildConfig.VERSION_NAME, 15, Ui.TEXT, true));
        updateStatusView = ui.text("", 13, Ui.MUTED, false);
        updates.addView(updateStatusView, ui.full(4, 0));
        updateProgressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        updateProgressBar.setMax(100);
        updates.addView(updateProgressBar, ui.full(8, 0));
        updateButton = ui.primary("");
        updateButton.setOnClickListener(v -> onUpdateButton());
        updates.addView(updateButton, ui.full(10, 0));
        p.addView(updates, ui.full());
        refreshUpdateViews();

        p.addView(ui.sectionLabel("VPN-приложение"));
        LinearLayout vpn = ui.card();
        vpn.addView(ui.text("AwayMode переключает VPN, открывая ссылки-команды. Для INCY подходят значения по умолчанию.", 13, Ui.MUTED, false));
        EditText connect = uriField(Store.connectUri(prefs));
        EditText disconnect = uriField(Store.disconnectUri(prefs));
        vpn.addView(ui.text("Включить VPN", 13, Ui.TEXT, true), ui.full(12, 4));
        vpn.addView(connect, ui.full());
        vpn.addView(ui.text("Выключить VPN", 13, Ui.TEXT, true), ui.full(10, 4));
        vpn.addView(disconnect, ui.full());
        LinearLayout tests = ui.row();
        TextView testOn = ui.secondary("Тест: вкл");
        testOn.setOnClickListener(v -> testUri(connect.getText().toString()));
        tests.addView(testOn, ui.weight(0));
        TextView testOff = ui.secondary("Тест: выкл");
        testOff.setOnClickListener(v -> testUri(disconnect.getText().toString()));
        tests.addView(testOff, ui.weight(8));
        TextView save = ui.primary("Сохранить");
        save.setOnClickListener(v -> {
            prefs.edit().putString(Store.CONNECT_URI, connect.getText().toString().trim())
                    .putString(Store.DISCONNECT_URI, disconnect.getText().toString().trim()).apply();
            EventLog.add(this, "Команды VPN: " + Store.connectUri(prefs) + " / " + Store.disconnectUri(prefs));
            toast("Сохранено");
            renderMore();
        });
        tests.addView(save, ui.weight(8));
        vpn.addView(tests, ui.full(12, 0));
        vpn.addView(ui.divider(), dividerParams());
        LinearLayout checkRow = ui.row();
        LinearLayout checkText = ui.column();
        checkText.addView(ui.text("Сверять с состоянием VPN", 15, Ui.TEXT, true));
        checkText.addView(ui.text("Не дёргать VPN-приложение, если VPN уже в нужном состоянии, и напомнить уведомлением, если переключение не сработало.", 13, Ui.MUTED, false), ui.full(2, 0));
        checkRow.addView(checkText, ui.weight(0));
        Switch check = new Switch(this);
        check.setChecked(Store.checkVpnState(prefs));
        check.setOnCheckedChangeListener((v, on) -> prefs.edit().putBoolean(Store.CHECK_VPN_STATE, on).apply());
        checkRow.addView(check);
        vpn.addView(checkRow);
        p.addView(vpn, ui.full());

        p.addView(ui.sectionLabel("Работа в фоне"));
        LinearLayout background = ui.card();
        TextView battery = ui.secondary("Ограничения батареи");
        battery.setOnClickListener(v -> requestBatteryExemption());
        background.addView(battery, ui.full());
        if (Health.isXiaomi()) {
            TextView miui = ui.secondary("Автозапуск и всплывающие окна (Xiaomi)");
            miui.setOnClickListener(v -> openXiaomiPermissions());
            background.addView(miui, ui.full(8, 0));
        }
        TextView details = ui.secondary("Все настройки приложения");
        details.setOnClickListener(v -> openAppDetails());
        background.addView(details, ui.full(8, 0));
        p.addView(background, ui.full());

        p.addView(ui.sectionLabel("О приложении"));
        LinearLayout about = ui.card();
        about.addView(ui.text("AwayMode выключает VPN в доверенных Wi-Fi сетях и включает его везде остальном.", 13, Ui.MUTED, false));
        TextView github = ui.link("Исходный код и релизы на GitHub →", Ui.BLUE);
        github.setPadding(0, ui.dp(10), 0, 0);
        github.setOnClickListener(v -> open(new Intent(Intent.ACTION_VIEW, Uri.parse(Updater.repoUrl()))));
        about.addView(github);
        p.addView(about, ui.full());
    }

    private EditText uriField(String value) {
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setText(value);
        field.setTextSize(14);
        field.setTextColor(Ui.TEXT);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        field.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
        field.setBackground(ui.rounded(Ui.NEUTRAL_BG, 10, 0));
        return field;
    }

    private void testUri(String uri) {
        String value = uri.trim();
        if (value.isEmpty()) { toast("Команда пустая"); return; }
        try {
            startActivity(WifiMonitorService.vpnIntent(value));
            EventLog.add(this, "Тест команды " + value);
        } catch (ActivityNotFoundException e) {
            toast("Нет приложения, которое понимает " + value);
        } catch (RuntimeException e) {
            toast("Не удалось открыть: " + e.getClass().getSimpleName());
        }
    }

    // ---- Updates ----

    private void onUpdateButton() {
        if (updateBusy) return;
        if (latestRelease != null && Updater.isNewer(latestRelease.tag)) downloadAndInstall(latestRelease);
        else checkForUpdates(false, Updater.isNewer(prefs.getString(Store.UPDATE_TAG, "")));
    }

    private void checkForUpdates(boolean silent, boolean installIfNewer) {
        if (updateBusy) return;
        updateBusy = true;
        if (!silent) setUpdateState("Проверяю GitHub…", -1);
        new Thread(() -> {
            try {
                Updater.Release release = Updater.fetchLatest();
                prefs.edit().putString(Store.UPDATE_TAG, release.tag)
                        .putLong(Store.UPDATE_CHECKED_AT, System.currentTimeMillis()).apply();
                runOnUiThread(() -> {
                    updateBusy = false;
                    latestRelease = release;
                    boolean newer = Updater.isNewer(release.tag);
                    setUpdateState(newer ? "Доступна версия " + release.tag : "Это последняя версия", -1);
                    if (!silent) EventLog.add(this, newer ? "Найдено обновление " + release.tag : "Обновлений нет");
                    if (newer && installIfNewer) downloadAndInstall(release);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    updateBusy = false;
                    if (!silent) {
                        setUpdateState("Не удалось проверить: " + e.getMessage(), -1);
                        EventLog.add(this, "Проверка обновления не удалась: " + e.getMessage());
                    } else {
                        refreshUpdateViews();
                    }
                });
            }
        }, "AwayMode-update-check").start();
    }

    private void downloadAndInstall(Updater.Release release) {
        if (!canInstallPackages()) {
            installAfterPermission = release;
            new AlertDialog.Builder(this)
                    .setTitle("Разреши установку обновлений")
                    .setMessage("Android попросит разрешить AwayMode устанавливать приложения. Это нужно только для обновлений; после разрешения вернись назад — установка продолжится.")
                    .setPositiveButton("Открыть", (d, w) -> open(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + getPackageName()))))
                    .setNegativeButton("Отмена", (d, w) -> installAfterPermission = null)
                    .show();
            return;
        }
        updateBusy = true;
        setUpdateState("Скачиваю " + release.tag + "…", 0);
        new Thread(() -> {
            try {
                File apk = Updater.download(this, release, percent -> runOnUiThread(() -> {
                    updateProgress = percent;
                    refreshUpdateViews();
                }));
                runOnUiThread(() -> setUpdateState("Передаю установщику Android…", -1));
                Updater.install(this, apk);
                EventLog.add(this, "Обновление " + release.tag + " скачано и передано установщику");
                runOnUiThread(() -> {
                    updateBusy = false;
                    setUpdateState("Подтверди установку в окне Android", -1);
                });
            } catch (Exception e) {
                EventLog.add(this, "Обновление не удалось: " + e.getMessage());
                runOnUiThread(() -> {
                    updateBusy = false;
                    setUpdateState("Ошибка: " + e.getMessage(), -1);
                });
            }
        }, "AwayMode-update-install").start();
    }

    private boolean canInstallPackages() {
        return Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls();
    }

    private void setUpdateState(String status, int progress) {
        updateStatus = status;
        updateProgress = progress;
        refreshUpdateViews();
    }

    private void refreshUpdateViews() {
        if (updateStatusView == null || isDestroyed()) return;
        String known = latestRelease != null ? latestRelease.tag : prefs.getString(Store.UPDATE_TAG, "");
        boolean newer = Updater.isNewer(known);
        String status = updateStatus;
        if (status == null) {
            long checked = prefs.getLong(Store.UPDATE_CHECKED_AT, 0);
            status = newer ? "Доступна версия " + known
                    : checked > 0 ? "Проверено " + formatTime(checked) + " · обновлений нет"
                    : "Ещё не проверялось";
        }
        updateStatusView.setText(status);
        updateProgressBar.setVisibility(updateBusy && updateProgress >= 0 ? View.VISIBLE : View.GONE);
        if (updateProgress >= 0) updateProgressBar.setProgress(updateProgress);
        updateButton.setText(updateBusy ? "Подожди…" : newer ? "Обновить до " + known : "Проверить обновления");
        updateButton.setEnabled(!updateBusy);
        updateButton.setAlpha(updateBusy ? 0.5f : 1f);
    }

    // ---- Helpers ----

    private String formatTime(long millis) {
        if (millis <= 0) return "";
        SimpleDateFormat day = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
        boolean today = day.format(new Date(millis)).equals(day.format(new Date()));
        return new SimpleDateFormat(today ? "HH:mm" : "dd.MM HH:mm", Locale.getDefault()).format(new Date(millis));
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}

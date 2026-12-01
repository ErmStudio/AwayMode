package ru.awaymode.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Small rolling event log stored in SharedPreferences. */
final class EventLog {
    private static final int MAX_LINES = 200;

    private EventLog() {}

    static synchronized void add(Context context, String message) {
        SharedPreferences prefs = Store.prefs(context);
        String stamp = new SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()).format(new Date());
        List<String> lines = read(prefs);
        lines.add(stamp + "  " + message.replace('\n', ' '));
        int from = Math.max(0, lines.size() - MAX_LINES);
        StringBuilder out = new StringBuilder();
        for (int i = from; i < lines.size(); i++) {
            if (out.length() > 0) out.append('\n');
            out.append(lines.get(i));
        }
        prefs.edit().putString(Store.LOG, out.toString()).apply();
    }

    /** Oldest first. */
    static List<String> lines(Context context) {
        return read(Store.prefs(context));
    }

    static List<String> newestFirst(Context context) {
        List<String> lines = lines(context);
        Collections.reverse(lines);
        return lines;
    }

    static void clear(Context context) {
        Store.prefs(context).edit().remove(Store.LOG).apply();
    }

    private static List<String> read(SharedPreferences prefs) {
        List<String> lines = new ArrayList<>();
        for (String line : prefs.getString(Store.LOG, "").split("\n")) {
            if (!line.isEmpty()) lines.add(line);
        }
        return lines;
    }
}

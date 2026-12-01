package ru.awaymode.app;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.IntConsumer;

/** Tiny view toolkit: the app builds its UI in code to stay free of third-party libraries. */
final class Ui {
    // Palette tokens. Mutable statics so a single applyTheme() call re-colours every
    // render without touching every call site (the app builds its UI in code).
    static int BG = 0xFFF2F4F3;
    static int CARD = 0xFFFFFFFF;
    static int STROKE = 0xFFE1E7E4;
    static int TEXT = 0xFF16221D;
    static int MUTED = 0xFF66736D;
    static int GREEN = 0xFF1E7A4C;
    static int GREEN_BG = 0xFFE2F3E9;
    static int BLUE = 0xFF2457A6;
    static int BLUE_BG = 0xFFE3ECFA;
    static int AMBER = 0xFF7A5200;
    static int AMBER_BG = 0xFFFFF1D6;
    static int RED = 0xFFB3261E;
    static int NEUTRAL_BG = 0xFFEDF0EE;
    static int DARK = 0xFF203029;
    static int BLUE_SOLID = 0xFF2457A6;
    static int PRIMARY_FILL = 0xFF203029;
    static int PRIMARY_TEXT = 0xFFFFFFFF;

    /** Switch the whole palette between light and dark. */
    static void applyTheme(boolean dark) {
        if (dark) {
            BG = 0xFF0E1211;
            CARD = 0xFF171C1A;
            STROKE = 0xFF2A312E;
            TEXT = 0xFFE7EDEA;
            MUTED = 0xFF94A29C;
            GREEN = 0xFF4CC38A;
            GREEN_BG = 0xFF14301F;
            BLUE = 0xFF6FA8FF;
            BLUE_BG = 0xFF16233B;
            AMBER = 0xFFE6B450;
            AMBER_BG = 0xFF322612;
            RED = 0xFFF2685E;
            NEUTRAL_BG = 0xFF232A27;
            DARK = 0xFFE7EDEA;
            BLUE_SOLID = 0xFF2F6BD8;
            PRIMARY_FILL = 0xFFE7EDEA;
            PRIMARY_TEXT = 0xFF0E1211;
        } else {
            BG = 0xFFF2F4F3;
            CARD = 0xFFFFFFFF;
            STROKE = 0xFFE1E7E4;
            TEXT = 0xFF16221D;
            MUTED = 0xFF66736D;
            GREEN = 0xFF1E7A4C;
            GREEN_BG = 0xFFE2F3E9;
            BLUE = 0xFF2457A6;
            BLUE_BG = 0xFFE3ECFA;
            AMBER = 0xFF7A5200;
            AMBER_BG = 0xFFFFF1D6;
            RED = 0xFFB3261E;
            NEUTRAL_BG = 0xFFEDF0EE;
            DARK = 0xFF203029;
            BLUE_SOLID = 0xFF2457A6;
            PRIMARY_FILL = 0xFF203029;
            PRIMARY_TEXT = 0xFFFFFFFF;
        }
    }

    private final Context context;
    private final float density;

    Ui(Context context) {
        this.context = context;
        this.density = context.getResources().getDisplayMetrics().density;
    }

    int dp(int value) { return Math.round(value * density); }

    TextView text(CharSequence value, int sp, int color, boolean bold) {
        TextView t = new TextView(context);
        t.setText(value);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.12f);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    TextView title(String value) {
        TextView t = text(value, 24, TEXT, true);
        t.setPadding(dp(4), dp(8), dp(4), dp(12));
        return t;
    }

    TextView sectionLabel(String value) {
        TextView t = text(value.toUpperCase(java.util.Locale.ROOT), 11, MUTED, true);
        t.setLetterSpacing(0.06f);
        t.setPadding(dp(4), dp(14), dp(4), dp(6));
        return t;
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(context);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout row() {
        LinearLayout l = new LinearLayout(context);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    LinearLayout card() {
        LinearLayout l = column();
        l.setPadding(dp(16), dp(14), dp(16), dp(14));
        l.setBackground(rounded(CARD, 18, STROKE));
        return l;
    }

    LinearLayout card(int fill) {
        LinearLayout l = column();
        l.setPadding(dp(16), dp(14), dp(16), dp(14));
        l.setBackground(rounded(fill, 18, 0));
        return l;
    }

    GradientDrawable rounded(int fill, int radiusDp, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (stroke != 0) d.setStroke(Math.max(1, dp(1)), stroke);
        return d;
    }

    /** Filled button. */
    TextView button(String label, int fill, int textColor) {
        TextView b = text(label, 14, textColor, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        b.setMinHeight(dp(44));
        b.setBackground(rounded(fill, 12, 0));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    TextView primary(String label) { return button(label, PRIMARY_FILL, PRIMARY_TEXT); }

    TextView secondary(String label) { return button(label, NEUTRAL_BG, TEXT); }

    /** Plain text link-style button. */
    TextView link(String label, int color) {
        TextView b = text(label, 14, color, true);
        b.setPadding(dp(8), dp(8), dp(8), dp(8));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    /** Segmented control. selected = -1 means nothing chosen. */
    LinearLayout segmented(String[] labels, int selected, int[] activeFill, int[] activeText, IntConsumer onPick) {
        LinearLayout bar = row();
        bar.setPadding(dp(3), dp(3), dp(3), dp(3));
        bar.setBackground(rounded(NEUTRAL_BG, 12, 0));
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            boolean active = i == selected;
            TextView option = text(labels[i], 13, active ? activeText[i] : MUTED, active);
            option.setGravity(Gravity.CENTER);
            option.setMaxLines(1);
            option.setEllipsize(TextUtils.TruncateAt.END);
            option.setPadding(dp(6), dp(9), dp(6), dp(9));
            option.setBackground(active ? rounded(activeFill[i], 10, 0) : null);
            option.setClickable(true);
            option.setOnClickListener(v -> { if (index != selected) onPick.accept(index); });
            bar.addView(option, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        return bar;
    }

    TextView chip(String label, int fill, int textColor) {
        TextView c = text(label, 11, textColor, true);
        c.setPadding(dp(8), dp(3), dp(8), dp(3));
        c.setBackground(rounded(fill, 10, 0));
        return c;
    }

    LinearLayout.LayoutParams full() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    LinearLayout.LayoutParams full(int topDp, int bottomDp) {
        LinearLayout.LayoutParams p = full();
        p.topMargin = dp(topDp);
        p.bottomMargin = dp(bottomDp);
        return p;
    }

    LinearLayout.LayoutParams weight(int leftMarginDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        p.leftMargin = dp(leftMarginDp);
        return p;
    }

    View divider() {
        View v = new View(context);
        v.setBackgroundColor(STROKE);
        return v;
    }
}

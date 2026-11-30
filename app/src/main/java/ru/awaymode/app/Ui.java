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
    static final int BG = 0xFFF2F4F3;
    static final int CARD = 0xFFFFFFFF;
    static final int STROKE = 0xFFE1E7E4;
    static final int TEXT = 0xFF16221D;
    static final int MUTED = 0xFF66736D;
    static final int GREEN = 0xFF1E7A4C;
    static final int GREEN_BG = 0xFFE2F3E9;
    static final int BLUE = 0xFF2457A6;
    static final int BLUE_BG = 0xFFE3ECFA;
    static final int AMBER = 0xFF7A5200;
    static final int AMBER_BG = 0xFFFFF1D6;
    static final int RED = 0xFFB3261E;
    static final int NEUTRAL_BG = 0xFFEDF0EE;
    static final int DARK = 0xFF203029;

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

    TextView primary(String label) { return button(label, DARK, 0xFFFFFFFF); }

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

package dev.entrynav2.miniaa;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Colours and small view builders for the Mini-AA screens. */
final class Ui {
    static final int BG = Color.rgb(242, 245, 250);
    static final int CARD = Color.WHITE;
    static final int BORDER = Color.rgb(214, 222, 234);
    static final int TEXT = Color.rgb(20, 33, 58);
    static final int MUTED = Color.rgb(86, 103, 128);
    static final int HINT = Color.rgb(140, 152, 172);
    static final int ACCENT = Color.rgb(30, 99, 214);
    static final int SOFT_BLUE = Color.rgb(232, 240, 253);
    static final int SOFT_GRAY = Color.rgb(238, 242, 249);
    static final int OK = Color.rgb(22, 128, 61);
    static final int SOFT_GREEN = Color.rgb(231, 246, 236);
    static final int ERROR = Color.rgb(190, 45, 45);
    static final int SOFT_RED = Color.rgb(253, 236, 236);

    private final Context context;
    private final float density;

    Ui(Context context) {
        this.context = context;
        this.density = context.getResources().getDisplayMetrics().density;
    }

    int dp(int value) {
        return Math.round(value * density);
    }

    GradientDrawable rounded(int fill, int stroke, int radiusDp) {
        final GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radiusDp));
        drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    GradientDrawable fill(int fill, int radiusDp) {
        final GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    GradientDrawable circle(int fill) {
        final GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.OVAL);
        drawable.setColor(fill);
        return drawable;
    }

    TextView text(String value, float sizeSp, int color, boolean bold) {
        final TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        view.setLineSpacing(0f, 1.15f);
        return view;
    }

    LinearLayout column() {
        final LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    LinearLayout card() {
        final LinearLayout card = column();
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(rounded(CARD, BORDER, 16));
        return card;
    }

    Button primary(String label) {
        final Button button = button(label);
        button.setTextColor(Color.WHITE);
        button.setBackground(fill(ACCENT, 16));
        return button;
    }

    Button secondary(String label) {
        final Button button = button(label);
        button.setTextColor(ACCENT);
        button.setBackground(rounded(CARD, BORDER, 16));
        return button;
    }

    TextView link(String label) {
        final TextView view = text(label, 15, ACCENT, false);
        view.setPadding(dp(4), dp(8), dp(4), dp(8));
        view.setGravity(Gravity.CENTER);
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    private Button button(String label) {
        final Button button = new Button(context);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(17);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setPadding(dp(18), dp(15), dp(18), dp(15));
        button.setMinHeight(dp(56));
        button.setGravity(Gravity.CENTER);
        button.setStateListAnimator(null);
        return button;
    }

    void add(LinearLayout parent, View view, int topMarginDp) {
        final LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(topMarginDp);
        parent.addView(view, params);
    }

    void addCentered(LinearLayout parent, View view, int topMarginDp) {
        final LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(topMarginDp);
        params.gravity = Gravity.CENTER_HORIZONTAL;
        parent.addView(view, params);
    }
}

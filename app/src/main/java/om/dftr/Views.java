package om.dftr;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.Space;
import android.widget.TextView;

/** Small view factory so the screens stay short and consistent. */
public final class Views {
    private Views() {}

    public static final int PAPER = 0xFFF4F5F1;
    public static final int INK = 0xFF14221C;
    public static final int GREEN = 0xFF1F3D32;
    public static final int MUTED = 0xFF6B736C;
    public static final int LINE = 0xFFE6E8E3;
    public static final int AMBER = 0xFFF5A524;
    public static final int DANGER = 0xFFE24B4B;
    public static final int WHITE = 0xFFFFFFFF;
    public static final int SOFT_GREEN = 0xFFE7F6EE;
    public static final int SOFT_AMBER = 0xFFFFF6E8;
    public static final int SOFT_RED = 0xFFFFF1F0;

    public static int dp(Context c, float d) {
        return Math.round(d * c.getResources().getDisplayMetrics().density);
    }

    public static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return t;
    }

    public static GradientDrawable round(int color, float radiusDp, Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static GradientDrawable stroked(int fill, int stroke, float radiusDp, Context c) {
        GradientDrawable g = round(fill, radiusDp, c);
        g.setStroke(dp(c, 1), stroke);
        return g;
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(round(WHITE, 16, c));
        int p = dp(c, 16);
        l.setPadding(p, p, p, p);
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static void margins(View v, int l, int t, int r, int b) {
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (!(lp instanceof LinearLayout.LayoutParams)) {
            lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) lp;
        p.setMargins(dp(v.getContext(), l), dp(v.getContext(), t),
                dp(v.getContext(), r), dp(v.getContext(), b));
        v.setLayoutParams(p);
    }

    public static void weight(View v, float w) {
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (!(lp instanceof LinearLayout.LayoutParams)) {
            lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) lp;
        p.width = 0;
        p.weight = w;
        v.setLayoutParams(p);
    }

    public static Space spacer(Context c, int heightDp) {
        Space s = new Space(c);
        s.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, heightDp)));
        return s;
    }

    public static TextView chip(Context c, String label, boolean active) {
        TextView t = text(c, label, 13, active ? WHITE : GREEN, active);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8));
        t.setBackground(round(active ? GREEN : SOFT_GREEN, 18, c));
        t.setClickable(true);
        return t;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 1));
        v.setLayoutParams(p);
        return v;
    }

    public static View sectionTitle(Context c, String title) {
        return sectionTitle(c, title, null, null);
    }

    public static View sectionTitle(Context c, String title, String action, Runnable onAction) {
        LinearLayout row = row(c);
        row.setPadding(dp(c, 18), dp(c, 18), dp(c, 18), dp(c, 6));
        TextView t = text(c, title, 16, INK, true);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (action != null) {
            TextView a = text(c, action, 13, GREEN, true);
            a.setPadding(dp(c, 8), 0, 0, 0);
            a.setClickable(true);
            a.setOnClickListener(v -> onAction.run());
            row.addView(a);
        }
        return row;
    }

    public static ColorStateList tint(int color) {
        return ColorStateList.valueOf(color);
    }
}

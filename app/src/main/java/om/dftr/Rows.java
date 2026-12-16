package om.dftr;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Shared transaction and category rows. */
public final class Rows {
    private Rows() {}

    public static View txn(MainActivity a, Model.Txn t) {
        Context c = a;
        LinearLayout row = Views.row(c);
        row.setPadding(Views.dp(c, 10), Views.dp(c, 10), Views.dp(c, 10), Views.dp(c, 10));

        Model.Category cat = a.db().category(t.categoryId);
        TextView emoji = Views.text(c, cat == null ? "\uD83D\uDCE6" : cat.emoji, 18, Views.INK, false);
        emoji.setGravity(Gravity.CENTER);
        emoji.setBackground(Views.round(cat == null ? 0xFFF0F1EE : cat.tint, 20, c));
        emoji.setLayoutParams(new LinearLayout.LayoutParams(Views.dp(c, 40), Views.dp(c, 40)));
        row.addView(emoji);

        LinearLayout mid = Views.col(c);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.weight = 1;
        mlp.setMargins(Views.dp(c, 12), 0, Views.dp(c, 8), 0);
        mid.setLayoutParams(mlp);

        String catName = cat == null ? a.getString(R.string.category_none) : a.catName(t.categoryId);
        String title = t.merchant == null || t.merchant.isEmpty() ? catName : t.merchant;
        TextView name = Views.text(c, title, 15, Views.INK, true);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(name);

        String sub = catName + " \u00B7 " + Dates.dayMonth(t.atMillis, a.isArabic());
        if ("PENDING".equals(t.status)) sub += " \u00B7 " + a.getString(R.string.pending);
        else if ("EXPENSE".equals(t.kind) && "misc".equals(t.categoryId))
            sub += " \u00B7 " + a.getString(R.string.needs_category);
        TextView meta = Views.text(c, sub, 12, Views.MUTED, false);
        meta.setMaxLines(1);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(meta);
        row.addView(mid);

        int color = "INCOME".equals(t.kind) ? Views.GREEN
                : ("TRANSFER".equals(t.kind) ? Views.MUTED : Views.INK);
        TextView amount = Views.text(c, Money.pretty(t.amountMinor, t.currency, t.kind), 15, color, true);
        amount.setGravity(Gravity.END);
        row.addView(amount);

        row.setClickable(true);
        row.setOnClickListener(v -> a.openEdit(t.id));
        row.setOnLongClickListener(v -> {
            a.confirmDelete(t);
            return true;
        });
        return row;
    }

    public static View category(MainActivity a, String id, long amount, long max, long total) {
        Model.Category k = a.db().category(id);
        String name = k == null ? a.getString(R.string.category_none) : a.catName(id);
        String emoji = k == null ? "\uD83D\uDCE6" : k.emoji;
        int tint = k == null ? 0xFFF0F1EE : k.tint;
        return share(a, emoji, name, tint, amount, max, total);
    }

    public static View group(MainActivity a, Cats.Group g, long amount, long max, long total) {
        return share(a, g.emoji, a.isArabic() ? g.ar : g.en, g.tint, amount, max, total);
    }

    private static View share(MainActivity a, String glyph, String label, int tint,
                              long amount, long max, long total) {
        Context c = a;
        String currency = a.db().setting("currency", "OMR");

        LinearLayout row = Views.row(c);
        row.setPadding(0, Views.dp(c, 8), 0, Views.dp(c, 8));

        TextView emoji = Views.text(c, glyph, 16, Views.INK, false);
        emoji.setGravity(Gravity.CENTER);
        emoji.setBackground(Views.round(tint, 18, c));
        emoji.setLayoutParams(new LinearLayout.LayoutParams(Views.dp(c, 36), Views.dp(c, 36)));
        row.addView(emoji);

        LinearLayout col = Views.col(c);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.weight = 1;
        clp.setMargins(Views.dp(c, 10), 0, Views.dp(c, 10), 0);
        col.setLayoutParams(clp);

        LinearLayout labelRow = Views.row(c);
        labelRow.addView(Views.text(c, label, 14, Views.INK, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        long pct = total > 0 ? Math.round(100.0 * amount / total) : 0;
        labelRow.addView(Views.text(c, pct + "%", 12, Views.MUTED, false));
        col.addView(labelRow);

        ProgressBar bar = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgress((int) (1000L * amount / Math.max(1, max)));
        bar.setProgressTintList(Views.tint(Views.GREEN));
        bar.setProgressBackgroundTintList(Views.tint(Views.LINE));
        bar.setMinimumHeight(Views.dp(c, 6));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Views.dp(c, 6));
        blp.topMargin = Views.dp(c, 4);
        bar.setLayoutParams(blp);
        col.addView(bar);
        row.addView(col);

        row.addView(Views.text(c, Money.format(amount, currency), 13, Views.INK, true));
        return row;
    }
}

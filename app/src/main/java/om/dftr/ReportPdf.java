package om.dftr;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Renders the Reports screen as a full A4 PDF in the app's colours, using only the platform PdfDocument. */
final class ReportPdf {
    private static final int PAGE_W = 595, PAGE_H = 842, MARGIN = 40;
    private static final float ROW_H = 52;
    private static final float TXN_H = 18;

    static final class Line {
        final String label;
        final long amount;
        final long limit;
        final int tint;

        Line(String label, long amount, long limit, int tint) {
            this.label = label;
            this.amount = amount;
            this.limit = limit;
            this.tint = tint;
        }
    }

    static final class Txn {
        final String date, title, category, amount;
        final boolean income;

        Txn(String date, String title, String category, String amount, boolean income) {
            this.date = date;
            this.title = title;
            this.category = category;
            this.amount = amount;
            this.income = income;
        }
    }

    static final class Data {
        boolean arabic;
        String title, period, currency, largest;
        String heroLabel, incomeLabel, countLabel, avgLabel, largestLabel;
        String groupsTitle, subcategoriesTitle, budgetsTitle, transactionsTitle, noTransactions, footer;
        String colDate, colMerchant, colCategory, colAmount;
        long spent, income, average;
        int count;
        final List<Line> groups = new ArrayList<>();
        final List<Line> subcategories = new ArrayList<>();
        final List<Line> budgets = new ArrayList<>();
        final List<Txn> txns = new ArrayList<>();
    }

    private final PdfDocument doc = new PdfDocument();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Data d;
    private PdfDocument.Page page;
    private Canvas canvas;
    private int pageCount;
    private float y;

    private ReportPdf(Data data) {
        this.d = data;
    }

    static File write(Context context, Data data) throws Exception {
        ReportPdf pdf = new ReportPdf(data);
        pdf.render();
        File dir = new File(context.getCacheDir(), "reports");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("No cache folder");
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.ENGLISH).format(new Date());
        File file = new File(dir, "DFTR-Report-" + stamp + ".pdf");
        try (FileOutputStream out = new FileOutputStream(file)) {
            pdf.doc.writeTo(out);
        } finally {
            pdf.doc.close();
        }
        return file;
    }

    private void render() {
        newPage();
        text(d.title, start(0), y + 22, 22, Views.INK, true, startAlign());
        y += 34;
        text(d.period, start(0), y + 4, 10, Views.MUTED, false, startAlign());
        y += 22;

        float heroH = 80;
        fillRound(MARGIN, y, PAGE_W - MARGIN, y + heroH, 18, Views.GREEN);
        text(d.heroLabel, start(18), y + 26, 11, 0xFFC8D8D0, false, startAlign());
        text(Money.format(d.spent, d.currency), start(18), y + 60, 26, Views.WHITE, true, startAlign());
        y += heroH + 14;

        String[] labels = {d.incomeLabel, d.countLabel, d.avgLabel, d.largestLabel};
        String[] values = {
                Money.format(d.income, d.currency), String.valueOf(d.count),
                Money.format(d.average, d.currency), d.largest
        };
        int[] colors = {Views.GREEN, Views.INK, Views.INK, Views.INK};
        float cardW = (PAGE_W - 2 * MARGIN - 10) / 2f;
        float cardH = 58;
        for (int i = 0; i < 4; i += 2) {
            ensure(cardH + 10);
            for (int j = 0; j < 2; j++) {
                int k = i + j;
                float cx = d.arabic ? PAGE_W - MARGIN - (j + 1) * cardW - j * 10 : MARGIN + j * (cardW + 10);
                fillRound(cx, y, cx + cardW, y + cardH, 14, Views.WHITE);
                float tx = d.arabic ? cx + cardW - 14 : cx + 14;
                text(labels[k], tx, y + 20, 10, Views.MUTED, false, startAlign());
                text(values[k], tx, y + 42, 14, colors[k], true, startAlign());
            }
            y += cardH + 10;
        }
        y += 6;

        bars(d.groupsTitle, d.groups, true);
        bars(d.subcategoriesTitle, d.subcategories, true);

        if (!d.budgets.isEmpty()) {
            sectionTitle(d.budgetsTitle);
            for (Line l : d.budgets) {
                double ratio = l.limit > 0 ? (double) l.amount / l.limit : 0;
                row(l.label, Money.format(l.amount, d.currency) + " / " + Money.format(l.limit, d.currency),
                        Math.min(1, ratio), ratio > 1 ? Views.DANGER : Views.GREEN, 0, 14);
            }
        }

        transactions();

        ensure(30);
        text(d.footer, start(0), y + 12, 9, Views.MUTED, false, startAlign());
        doc.finishPage(page);
        page = null;
    }

    private void bars(String title, List<Line> lines, boolean withDot) {
        if (lines.isEmpty()) return;
        sectionTitle(title);
        long total = 0, max = 1;
        for (Line l : lines) {
            total += l.amount;
            max = Math.max(max, l.amount);
        }
        for (Line l : lines) {
            int pct = total > 0 ? (int) Math.round(100.0 * l.amount / total) : 0;
            row(l.label + " \u00B7 " + pct + "%", Money.format(l.amount, d.currency),
                    (double) l.amount / max, Views.GREEN, withDot ? l.tint : 0, 46);
        }
    }

    private void transactions() {
        sectionTitle(d.transactionsTitle);
        if (d.txns.isEmpty()) {
            ensure(24);
            text(d.noTransactions, start(0), y + 12, 11, Views.MUTED, false, startAlign());
            y += 24;
            return;
        }
        tableHeader();
        int i = 0;
        for (Txn t : d.txns) {
            if (y + TXN_H > PAGE_H - MARGIN) {
                newPage();
                tableHeader();
            }
            if (i % 2 == 0) fillRound(MARGIN, y, PAGE_W - MARGIN, y + TXN_H, 4, Views.WHITE);
            float baseline = y + 12;
            text(t.date, start(6), baseline, 9, Views.MUTED, false, startAlign());
            text(t.title, start(92), baseline, 9, Views.INK, false, startAlign());
            text(t.category, start(250), baseline, 9, Views.MUTED, false, startAlign());
            text(t.amount, end(6), baseline, 9, t.income ? Views.GREEN : Views.INK, true, endAlign());
            y += TXN_H;
            i++;
        }
        y += 10;
    }

    private void tableHeader() {
        text(d.colDate, start(6), y + 10, 9, Views.MUTED, true, startAlign());
        text(d.colMerchant, start(92), y + 10, 9, Views.MUTED, true, startAlign());
        text(d.colCategory, start(250), y + 10, 9, Views.MUTED, true, startAlign());
        text(d.colAmount, end(6), y + 10, 9, Views.MUTED, true, endAlign());
        y += 16;
    }

    private void sectionTitle(String title) {
        ensure(34);
        y += 6;
        text(title, start(0), y + 14, 14, Views.INK, true, startAlign());
        y += 24;
    }

    private void row(String title, String value, double ratio, int barColor, int dotColor, float titleInset) {
        ensure(ROW_H + 8);
        fillRound(MARGIN, y, PAGE_W - MARGIN, y + ROW_H, 14, Views.WHITE);
        if (dotColor != 0) fillRound(start(14), y + 12, start(14) + 22, y + 34, 7, dotColor);
        text(title, start(titleInset), y + 22, 12, Views.INK, true, startAlign());
        text(value, end(14), y + 22, 12, Views.INK, true, endAlign());

        float a = Math.min(start(14), end(14));
        float b = Math.max(start(14), end(14));
        fillRound(a, y + 36, b, y + 42, 3, Views.LINE);
        float filled = (float) (b - a) * (float) Math.max(0, Math.min(1, ratio));
        if (filled > 0) {
            if (d.arabic) fillRound(b - filled, y + 36, b, y + 42, 3, barColor);
            else fillRound(a, y + 36, a + filled, y + 42, 3, barColor);
        }
        y += ROW_H + 8;
    }

    private void newPage() {
        if (page != null) doc.finishPage(page);
        pageCount++;
        page = doc.startPage(new PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageCount).create());
        canvas = page.getCanvas();
        canvas.drawColor(Views.PAPER);
        y = MARGIN;
    }

    private void ensure(float height) {
        if (y + height > PAGE_H - MARGIN) newPage();
    }

    private float start(float inset) {
        return d.arabic ? PAGE_W - MARGIN - inset : MARGIN + inset;
    }

    private float end(float inset) {
        return d.arabic ? MARGIN + inset : PAGE_W - MARGIN - inset;
    }

    private Paint.Align startAlign() {
        return d.arabic ? Paint.Align.RIGHT : Paint.Align.LEFT;
    }

    private Paint.Align endAlign() {
        return d.arabic ? Paint.Align.LEFT : Paint.Align.RIGHT;
    }

    private void text(String value, float x, float baseline, float size, int color, boolean bold, Paint.Align align) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        paint.setTextAlign(align);
        canvas.drawText(value == null ? "" : value, x, baseline, paint);
    }

    private void fillRound(float left, float top, float right, float bottom, float radius, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        canvas.drawRoundRect(new RectF(left, top, right, bottom), radius, radius, paint);
    }
}

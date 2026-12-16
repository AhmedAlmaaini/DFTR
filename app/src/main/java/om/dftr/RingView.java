package om.dftr;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** A deliberately small donut used on Home. */
public class RingView extends View {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float progress = 0f;

    public RingView(Context c) {
        super(c);
        float stroke = dp(9);
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(stroke);
        track.setColor(0xFFE6E8E3);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeWidth(stroke);
        arc.setStrokeCap(Paint.Cap.ROUND);
        arc.setColor(0xFF1F3D32);
        label.setColor(0xFF14221C);
        label.setTextSize(dp(15));
        label.setTextAlign(Paint.Align.CENTER);
        label.setTypeface(Typeface.DEFAULT_BOLD);
    }

    public void setProgress(float p) {
        progress = Math.max(0f, Math.min(1f, p));
        invalidate();
    }

    public void setColor(int color) {
        arc.setColor(color);
        invalidate();
    }

    public void setLabelColor(int color) {
        label.setColor(color);
        invalidate();
    }

    private float dp(float d) {
        return d * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth();
        float h = getHeight();
        float r = Math.min(w, h) / 2f - dp(9) / 2f;
        if (r <= 0) return;
        float cx = w / 2f;
        float cy = h / 2f;
        c.drawCircle(cx, cy, r, track);
        c.drawArc(new RectF(cx - r, cy - r, cx + r, cy + r), -90, 360 * progress, false, arc);
        String pct = Math.round(progress * 100) + "%";
        Paint.FontMetrics fm = label.getFontMetrics();
        float y = cy - (fm.ascent + fm.descent) / 2f;
        c.drawText(pct, cx, y, label);
    }
}

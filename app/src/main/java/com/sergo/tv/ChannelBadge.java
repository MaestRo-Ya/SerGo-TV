package com.sergo.tv;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

/** Offline, size-independent channel artwork. Drawn locally; no logo downloads. */
final class ChannelBadge extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mark = new Path();
    private final String monogram;
    private final int tone;
    private final int accent;
    private int alpha = 255;
    private ColorFilter filter;

    ChannelBadge(String monogram, int tone, int accent, int width, int height) {
        this.monogram = monogram; this.tone = tone; this.accent = accent;
        setBounds(0, 0, width, height);
        paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        paint.setTextAlign(Paint.Align.CENTER);
        mark.moveTo(44f, 4f); mark.lineTo(54f, 4f); mark.lineTo(54f, 14f); mark.close();
    }
    private void ink(int color) {
        paint.setColor(color);
        paint.setAlpha(Color.alpha(color) * alpha / 255);
        paint.setColorFilter(filter);
    }
    @Override public void draw(Canvas canvas) {
        Rect r = getBounds();
        if (r.isEmpty()) return;
        int state = canvas.save();
        canvas.translate(r.left, r.top);
        canvas.scale(r.width() / 58f, r.height() / 36f);
        ink(tone);
        canvas.drawRoundRect(0.4f, 0.4f, 57.6f, 35.6f, 7, 7, paint);
        ink(0x44ffffff);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(.75f);
        canvas.drawRoundRect(0.75f, 0.75f, 57.25f, 35.25f, 7, 7, paint);
        paint.setStyle(Paint.Style.FILL);
        ink(accent);
        canvas.drawPath(mark, paint);
        canvas.drawRoundRect(7, 28, 19, 30, 1, 1, paint);
        ink(Color.WHITE);
        paint.setTextSize(16f);
        float measure = paint.measureText(monogram);
        if (measure > 46f) paint.setTextSize(16f * 46f / measure);
        Paint.FontMetrics fm = paint.getFontMetrics();
        canvas.drawText(monogram, 29f, 16f - (fm.ascent + fm.descent) / 2f, paint);
        canvas.restoreToCount(state);
    }
    @Override public void setAlpha(int a) { alpha = a; invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter v) { filter = v; invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}

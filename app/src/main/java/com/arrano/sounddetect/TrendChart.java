package com.arrano.sounddetect;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

final class TrendChart extends View {
    private static final long WINDOW_MS = 30_000;
    private static final int CAPACITY = 320;

    private final long[] times = new long[CAPACITY];
    private final double[] levels = new double[CAPACITY];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path line = new Path();
    private final float density;
    private final int accent;
    private final int muted;
    private int first;
    private int count;
    private float offset;

    TrendChart(Context context, int accent, int muted) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        this.accent = accent;
        this.muted = muted;
        setContentDescription("最近 30 秒的 dBA 讀數曲線");
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    void addReading(long time, double level) {
        int next = index(count);
        times[next] = time;
        levels[next] = level;
        if (count == CAPACITY) first = index(1);
        else count++;

        long cutoff = time - WINDOW_MS;
        // Retain the preceding point so a segment can cross the left edge.
        while (count > 2 && times[index(1)] < cutoff) {
            first = index(1);
            count--;
        }
        invalidate();
    }

    void clear() {
        first = 0;
        count = 0;
        invalidate();
    }

    void setOffset(float offset) {
        this.offset = offset;
        invalidate();
    }

    private int index(int position) {
        return (first + position) % CAPACITY;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float left = 42 * density;
        float top = 11 * density;
        float right = getWidth() - 6 * density;
        float bottom = getHeight() - 23 * density;
        if (right <= left || bottom <= top) return;

        long cutoff = count == 0 ? 0 : times[index(count - 1)] - WINDOW_MS;
        double low = 40;
        double high = 80;
        if (count > 0) {
            double min = levels[index(count - 1)] + offset;
            double max = min;
            for (int i = 0; i < count; i++) {
                int sample = index(i);
                if (times[sample] < cutoff) continue;
                double value = levels[sample] + offset;
                min = Math.min(min, value);
                max = Math.max(max, value);
            }
            low = Math.floor(min / 10) * 10;
            high = Math.ceil(max / 10) * 10;
            if (high - low < 20) {
                high = low + 20;
                if (min - low < 5) {
                    low -= 10;
                    high -= 10;
                }
            }
        }

        drawGrid(canvas, left, top, right, bottom, low, high);
        if (count == 0) {
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("開始測量後顯示曲線", (left + right) / 2, (top + bottom) / 2 - 6 * density, paint);
            return;
        }

        line.rewind();
        float x = right;
        float y = bottom;
        for (int i = 0; i < count; i++) {
            int sample = index(i);
            x = left + (right - left) * (times[sample] - cutoff) / WINDOW_MS;
            y = bottom - (bottom - top) * (float) ((levels[sample] + offset - low) / (high - low));
            if (i == 0) line.moveTo(x, y);
            else line.lineTo(x, y);
        }
        canvas.save();
        canvas.clipRect(left - 3 * density, top - 3 * density, right + 3 * density, bottom + 3 * density);
        paint.setColor(accent);
        paint.setStrokeWidth(2 * density);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawPath(line, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(x, y, 2.5f * density, paint);
        canvas.restore();
    }

    private void drawGrid(Canvas canvas, float left, float top, float right, float bottom, double low, double high) {
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(11 * density);
        paint.setStrokeWidth(density);
        paint.setTextAlign(Paint.Align.RIGHT);
        for (int row = 0; row <= 2; row++) {
            float y = top + (bottom - top) * row / 2;
            paint.setColor(0xff374940);
            canvas.drawLine(left, y, right, y, paint);
            paint.setColor(muted);
            String label = Integer.toString((int) (high - (high - low) * row / 2));
            canvas.drawText(label, left - 8 * density, y + 4 * density, paint);
        }
        float labelY = getHeight() - 5 * density;
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("30 秒前", left, labelY, paint);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("15 秒前", (left + right) / 2, labelY, paint);
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("現在", right, labelY, paint);
    }
}

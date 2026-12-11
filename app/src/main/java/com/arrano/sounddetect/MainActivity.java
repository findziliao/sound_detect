package com.arrano.sounddetect;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int BACKGROUND = 0xff101615;
    private static final int PANEL = 0xff1b2421;
    private static final int INK = 0xfff4f7f2;
    private static final int MUTED = 0xffb2c2b9;
    private static final int ACCENT = 0xffc9f781;
    private static final int WARNING = 0xffffbc85;
    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;
    private static final float DEFAULT_OFFSET = 100;

    private Gauge gauge;
    private TrendChart trend;
    private TextView current, maximum, status, units, note;
    private Button toggle, reset, calibrate;
    private SoundMeter meter;
    private float offset;
    private boolean calibrated;
    private double latest = Double.NaN;
    private double highest = Double.NaN;
    private int generation;
    private long clippedUntil;
    private String restingStatus = "等待開始";

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        offset = getPreferences(MODE_PRIVATE).getFloat("offset", DEFAULT_OFFSET);
        calibrated = getPreferences(MODE_PRIVATE).contains("offset");
        buildUi();
        refresh();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BACKGROUND);
        FrameLayout page = new FrameLayout(this);
        scroll.addView(page);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(20), dp(22), dp(20), dp(24));
        FrameLayout.LayoutParams columnParams = new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        page.addView(column, columnParams);
        page.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int width = Math.min(right - left, dp(480));
            if (width > 0 && columnParams.width != width) {
                columnParams.width = width;
                column.setLayoutParams(columnParams);
            }
        });

        TextView title = label("分貝儀", 34, INK, true);
        column.addView(title);
        status = label("", 14, MUTED, false);
        add(column, status, 4);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(shape(PANEL, 24));
        panel.setPadding(dp(16), dp(12), dp(16), dp(16));
        add(column, panel, 20);

        FrameLayout face = new FrameLayout(this);
        panel.addView(face, new LinearLayout.LayoutParams(MATCH, dp(200)));
        gauge = new Gauge();
        face.addView(gauge, new FrameLayout.LayoutParams(MATCH, MATCH));
        LinearLayout readout = new LinearLayout(this);
        readout.setOrientation(LinearLayout.VERTICAL);
        readout.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams readoutParams = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        readoutParams.bottomMargin = dp(34);
        face.addView(readout, readoutParams);
        current = label("—", 51, INK, false);
        current.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        current.setIncludeFontPadding(false);
        units = label("", 13, ACCENT, true);
        readout.addView(current);
        readout.addView(units);

        LinearLayout footer = new LinearLayout(this);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        TextView peakLabel = label("最高讀數", 15, MUTED, false);
        footer.addView(peakLabel, new LinearLayout.LayoutParams(0, WRAP, 1));
        maximum = label("—", 20, INK, true);
        footer.addView(maximum);
        add(panel, footer, 0);

        toggle = button("開始測量", ACCENT, BACKGROUND, v -> {
            if (meter != null) {
                stop();
                restingStatus = "已暫停";
                refresh();
            } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                start();
            } else {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            }
        });
        add(column, toggle, 16);
        LinearLayout actions = new LinearLayout(this);
        reset = button("重設最高值", PANEL, INK, v -> {
            highest = Double.NaN;
            refresh();
        });
        calibrate = button("校準", PANEL, INK, v -> calibrate());
        LinearLayout.LayoutParams action = new LinearLayout.LayoutParams(0, WRAP, 1);
        action.rightMargin = dp(8);
        actions.addView(reset, action);
        actions.addView(calibrate, new LinearLayout.LayoutParams(0, WRAP, 1));
        add(column, actions, 8);

        LinearLayout history = new LinearLayout(this);
        history.setOrientation(LinearLayout.VERTICAL);
        history.setPadding(dp(16), dp(10), dp(16), dp(8));
        history.setBackground(shape(PANEL, 20));
        history.addView(label("分貝曲線", 16, INK, true));
        trend = new TrendChart(this, ACCENT, MUTED);
        trend.setOffset(offset);
        history.addView(trend, new LinearLayout.LayoutParams(MATCH, dp(104)));
        add(column, history, 12);

        note = label("", 13, MUTED, false);
        add(column, note, 12);
        setContentView(scroll);
    }

    private void start() {
        int session = ++generation;
        latest = Double.NaN;
        clippedUntil = 0;
        try {
            meter = new SoundMeter(this, new SoundMeter.Listener() {
                @Override
                public void onLevel(double level, boolean clipped) {
                    long measuredAt = SystemClock.elapsedRealtime();
                    runOnUiThread(() -> {
                        if (session != generation) return;
                        latest = level;
                        trend.addReading(measuredAt, level);
                        if (clipped) {
                            clippedUntil = SystemClock.elapsedRealtime() + 1200;
                        } else if (!Double.isFinite(highest) || latest > highest) {
                            highest = latest;
                        }
                        refresh();
                    });
                }

                @Override
                public void onError() {
                    runOnUiThread(() -> {
                        if (session != generation) return;
                        stop();
                        restingStatus = "麥克風讀取中斷，請重試";
                        refresh();
                    });
                }
            });
            trend.clear();
        } catch (SecurityException error) {
            restingStatus = "請在 Android 設定允許麥克風權限";
        } catch (RuntimeException error) {
            restingStatus = "無法開啟麥克風，請重試";
        }
        refresh();
    }

    private void stop() {
        generation++;
        if (meter != null) {
            meter.close();
            meter = null;
        }
        clippedUntil = 0;
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (meter != null) {
            stop();
            restingStatus = "已暫停";
            refresh();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != 1) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            start();
        } else {
            restingStatus = "請在 Android 設定允許麥克風權限";
            refresh();
        }
    }

    private void refresh() {
        boolean measuring = meter != null;
        boolean clipped = measuring && SystemClock.elapsedRealtime() < clippedUntil;
        current.setText(format(latest));
        maximum.setText(Double.isFinite(highest) ? format(highest) + " dBA" : "—");
        units.setText(calibrated ? "dBA · 已校準" : "dBA · 估算");
        status.setText(clipped ? "麥克風訊號已飽和" : measuring ? "測量中" : restingStatus);
        status.setTextColor(clipped ? WARNING : measuring ? ACCENT : MUTED);
        note.setText(calibrated ? "A 加權 · Fast（125 ms）" : "A 加權 · Fast（125 ms） · 可用實體分貝計校準");
        toggle.setText(measuring ? "暫停測量" : "開始測量");
        reset.setEnabled(Double.isFinite(highest));
        reset.setAlpha(reset.isEnabled() ? 1 : 0.52f);
        calibrate.setEnabled((measuring && latest > -120 && !clipped) || calibrated);
        calibrate.setAlpha(calibrate.isEnabled() ? 1 : 0.52f);
        gauge.level = latest + offset;
        gauge.invalidate();
    }

    private void calibrate() {
        boolean available = meter != null && Double.isFinite(latest)
                && SystemClock.elapsedRealtime() >= clippedUntil && latest > -120;
        if (!available) {
            new AlertDialog.Builder(this)
                    .setTitle("校準")
                    .setMessage("請在聲音穩定時開始測量，再輸入實體分貝計的 dBA 讀數。")
                    .setPositiveButton("關閉", null)
                    .setNeutralButton("清除校準", (dialog, which) -> applyCalibration(DEFAULT_OFFSET, false))
                    .show();
            return;
        }
        double captured = latest;
        EditText reference = new EditText(this);
        reference.setSingleLine();
        reference.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        reference.setHint("參考讀數（dBA）");
        FrameLayout field = new FrameLayout(this);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(MATCH, WRAP);
        params.setMargins(dp(24), dp(8), dp(24), 0);
        field.addView(reference, params);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("校準")
                .setMessage("已擷取手機當下讀數 " + format(captured) + " dBA。請輸入實體分貝計同一時間的 dBA 讀數。")
                .setView(field)
                .setNegativeButton("取消", null)
                .setPositiveButton("套用", null);
        if (calibrated) {
            builder.setNeutralButton("清除校準", (dialog, which) -> applyCalibration(DEFAULT_OFFSET, false));
        }
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(event -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                double value = Double.parseDouble(reference.getText().toString().trim().replace(',', '.'));
                if (!(value > 0 && value <= 150)) throw new NumberFormatException();
                applyCalibration((float) (value - captured), true);
                dialog.dismiss();
            } catch (NumberFormatException error) {
                reference.setError("請輸入大於 0、最多 150 的讀數");
            }
        }));
        dialog.show();
    }

    private void applyCalibration(float value, boolean save) {
        offset = value;
        trend.setOffset(value);
        calibrated = save;
        if (save) getPreferences(MODE_PRIVATE).edit().putFloat("offset", value).apply();
        else getPreferences(MODE_PRIVATE).edit().remove("offset").apply();
        refresh();
    }

    private String format(double level) {
        return Double.isFinite(level) ? String.format(Locale.ROOT, "%.1f", level + offset) : "—";
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private Button button(String text, int fill, int color, View.OnClickListener click) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(text);
        button.setTextSize(16);
        button.setTextColor(color);
        button.setMinHeight(dp(50));
        button.setBackground(shape(fill, 14));
        button.setForeground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(0x287f9a89), null, shape(-1, 14)));
        button.setOnClickListener(click);
        return button;
    }

    private GradientDrawable shape(int fill, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private void add(LinearLayout parent, View view, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.topMargin = dp(top);
        parent.addView(view, params);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class Gauge extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();
        private double level = Double.NaN;

        Gauge() {
            super(MainActivity.this);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float x = getWidth() / 2f;
            float y = dp(130);
            float radius = Math.min(x - dp(20), dp(112));
            if (radius <= 0) return;
            bounds.set(x - radius, y - radius, x + radius, y + radius);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(8));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(0xff374940);
            canvas.drawArc(bounds, 155, 230, false, paint);
            if (Double.isFinite(level)) {
                float fraction = (float) Math.max(0, Math.min(1, (level - 20) / 100));
                paint.setColor(level >= 85 ? WARNING : ACCENT);
                canvas.drawArc(bounds, 155, 230 * fraction, false, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(dp(12));
            paint.setColor(MUTED);
            float labelRadius = radius - dp(22);
            for (int tick = 20; tick <= 120; tick += 20) {
                double angle = Math.toRadians(155 + (tick - 20) * 2.3);
                float tx = x + labelRadius * (float) Math.cos(angle);
                float ty = y + labelRadius * (float) Math.sin(angle) + dp(4);
                canvas.drawText(Integer.toString(tick), tx, ty, paint);
            }
        }
    }
}

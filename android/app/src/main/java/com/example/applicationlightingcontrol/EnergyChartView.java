package com.example.applicationlightingcontrol;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.example.applicationlightingcontrol.network.dto.EnergyPointDto;

import java.util.ArrayList;
import java.util.List;

/**
 * Простой столбчатый график энергии. Без сторонних библиотек: рисуем на Canvas.
 * Высота столбика пропорциональна энергии за интервал (Вт·ч).
 */
public class EnergyChartView extends View {

    private static final int MAX_LABELS = 7;

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final List<EnergyPointDto> points = new ArrayList<>();
    private String bucket = "hour";

    public EnergyChartView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        barPaint.setColor(ContextCompat.getColor(getContext(), R.color.violet));
        labelPaint.setColor(ContextCompat.getColor(getContext(), R.color.text_dark_muted));
        labelPaint.setTextSize(dp(11));
        labelPaint.setTextAlign(Paint.Align.CENTER);
        linePaint.setColor(0x22000000);
        linePaint.setStrokeWidth(dp(1));
    }

    public void setData(List<EnergyPointDto> data, String bucket) {
        points.clear();
        if (data != null) {
            points.addAll(data);
        }
        this.bucket = bucket == null ? "hour" : bucket;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (points.isEmpty()) {
            return;
        }

        float labelHeight = dp(18);
        float left = getPaddingLeft() + dp(4);
        float right = getWidth() - getPaddingRight() - dp(4);
        float top = getPaddingTop() + dp(6);
        float bottom = getHeight() - getPaddingBottom() - labelHeight;
        if (right <= left || bottom <= top) {
            return;
        }

        double maxEnergy = 0;
        for (EnergyPointDto point : points) {
            maxEnergy = Math.max(maxEnergy, point.energyWh);
        }
        if (maxEnergy <= 0) {
            maxEnergy = 1;
        }

        canvas.drawLine(left, bottom, right, bottom, linePaint);

        float slot = (right - left) / points.size();
        float barWidth = Math.max(dp(2), slot * 0.6f);
        int labelStep = Math.max(1, (int) Math.ceil(points.size() / (double) MAX_LABELS));

        for (int i = 0; i < points.size(); i++) {
            float centerX = left + slot * (i + 0.5f);
            double energy = Math.max(0, points.get(i).energyWh);
            float barHeight = (float) (energy / maxEnergy * (bottom - top));
            if (barHeight > 0) {
                canvas.drawRoundRect(centerX - barWidth / 2, bottom - barHeight,
                        centerX + barWidth / 2, bottom, dp(2), dp(2), barPaint);
            }
            if (i % labelStep == 0) {
                canvas.drawText(labelFor(points.get(i).ts), centerX,
                        getHeight() - getPaddingBottom() - dp(2), labelPaint);
            }
        }
    }

    private String labelFor(String ts) {
        // Берём часы и дату прямо из строки: устройство присылает ts в своём поясе,
        // а пересчёт в пояс телефона сдвинул бы подписи на несколько часов или дней.
        if (ts == null || ts.length() < 16) {
            return "";
        }
        if ("hour".equals(bucket)) {
            return ts.substring(11, 13);
        }
        return ts.substring(8, 10) + "." + ts.substring(5, 7);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}

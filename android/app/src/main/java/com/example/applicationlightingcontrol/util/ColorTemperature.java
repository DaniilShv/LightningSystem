package com.example.applicationlightingcontrol.util;

/**
 * Простая модель цвета для квадратика-подсказки: тёплый белый при 2700 K,
 * холодный при 6500 K, яркость 0 — чёрный. Точная физика здесь не нужна.
 */
public final class ColorTemperature {

    public static final int MIN_K = 2700;
    public static final int MAX_K = 6500;

    private static final int WARM_R = 255;
    private static final int WARM_G = 190;
    private static final int WARM_B = 120;

    private static final int COOL_R = 200;
    private static final int COOL_G = 225;
    private static final int COOL_B = 255;

    private ColorTemperature() {
    }

    public static int rgb(double kelvin, double brightnessPercent) {
        double t = (kelvin - MIN_K) / (double) (MAX_K - MIN_K);
        t = Math.max(0.0, Math.min(1.0, t));

        int red = (int) Math.round(WARM_R + (COOL_R - WARM_R) * t);
        int green = (int) Math.round(WARM_G + (COOL_G - WARM_G) * t);
        int blue = (int) Math.round(WARM_B + (COOL_B - WARM_B) * t);

        double scale = Math.max(0.0, Math.min(1.0, brightnessPercent / 100.0));
        red = (int) Math.round(red * scale);
        green = (int) Math.round(green * scale);
        blue = (int) Math.round(blue * scale);

        return 0xFF000000 | (red << 16) | (green << 8) | blue;
    }
}

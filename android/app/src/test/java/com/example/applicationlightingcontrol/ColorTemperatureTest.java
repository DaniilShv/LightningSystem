package com.example.applicationlightingcontrol;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.example.applicationlightingcontrol.util.ColorTemperature;

import org.junit.Test;

public class ColorTemperatureTest {

    @Test
    public void warmLightHasMoreRedAndLessBlueThanCool() {
        int warm = ColorTemperature.rgb(2700, 100);
        int cool = ColorTemperature.rgb(6500, 100);

        assertTrue(red(warm) > red(cool));
        assertTrue(blue(warm) < blue(cool));
    }

    @Test
    public void zeroBrightnessIsBlack() {
        assertEquals(0xFF000000, ColorTemperature.rgb(4000, 0));
    }

    @Test
    public void fullBrightnessIsOpaque() {
        assertEquals(0xFF, (ColorTemperature.rgb(4000, 100) >> 24) & 0xFF);
    }

    private int red(int color) {
        return (color >> 16) & 0xFF;
    }

    private int blue(int color) {
        return color & 0xFF;
    }
}

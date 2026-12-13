package com.example.applicationlightingcontrol;

import static org.junit.Assert.assertEquals;

import com.example.applicationlightingcontrol.util.EnergyPeriod;

import org.junit.Test;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

public class EnergyPeriodTest {

    // Так MaterialDatePicker передаёт дни: полночь UTC.
    private static final long DEC_12_UTC = 1_797_033_600_000L; // 2026-12-12T00:00:00Z
    private static final long DAY_MS = 24L * 60 * 60 * 1000;

    private static final TimeZone YEKATERINBURG = TimeZone.getTimeZone("Asia/Yekaterinburg");
    private static final TimeZone NEW_YORK = TimeZone.getTimeZone("America/New_York");

    @Test
    public void periodStartsAtLocalMidnightOfFirstDay() {
        Calendar from = EnergyPeriod.from(DEC_12_UTC, YEKATERINBURG);

        assertEquals("2026-12-12T00:00:00+05:00", iso(from, YEKATERINBURG));
    }

    @Test
    public void periodEndsAtMidnightAfterLastDay() {
        Calendar to = EnergyPeriod.to(DEC_12_UTC + 2 * DAY_MS, YEKATERINBURG);

        assertEquals("2026-12-15T00:00:00+05:00", iso(to, YEKATERINBURG));
    }

    @Test
    public void dayDoesNotShiftInZoneBehindUtc() {
        // Полночь UTC 12-го в Нью-Йорке — ещё вечер 11-го, но выбран всё равно 12-й.
        Calendar from = EnergyPeriod.from(DEC_12_UTC, NEW_YORK);

        assertEquals("2026-12-12T00:00:00-05:00", iso(from, NEW_YORK));
    }

    @Test
    public void dayCountIncludesBothEnds() {
        assertEquals(1, EnergyPeriod.dayCount(DEC_12_UTC, DEC_12_UTC));
        assertEquals(7, EnergyPeriod.dayCount(DEC_12_UTC, DEC_12_UTC + 6 * DAY_MS));
    }

    @Test
    public void shortPeriodIsHourlyLongPeriodIsDaily() {
        assertEquals("hour", EnergyPeriod.bucket(1));
        assertEquals("hour", EnergyPeriod.bucket(2));
        assertEquals("day", EnergyPeriod.bucket(3));
    }

    @Test
    public void labelShowsOneDayOrRange() {
        assertEquals("12.12.2026", EnergyPeriod.label(DEC_12_UTC, DEC_12_UTC));
        assertEquals("12.12.2026 – 14.12.2026",
                EnergyPeriod.label(DEC_12_UTC, DEC_12_UTC + 2 * DAY_MS));
    }

    private String iso(Calendar calendar, TimeZone zone) {
        SimpleDateFormat format =
                new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT);
        format.setTimeZone(zone);
        return format.format(calendar.getTime());
    }
}

package com.example.applicationlightingcontrol.util;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Свой период для графика энергии: дни из календаря → параметры запроса {@code GET /energy}.
 * Без Android-классов, поэтому проверяется обычными тестами.
 *
 * <p>Календарь выбора дат (MaterialDatePicker) отдаёт выбранный день как полночь UTC
 * в миллисекундах. Поэтому день берём в UTC, а границы периода строим в поясе телефона.
 */
public final class EnergyPeriod {

    /** До двух суток показываем по часам, дольше — по дням: иначе столбиков слишком много. */
    public static final int MAX_HOURLY_DAYS = 2;

    private static final long DAY_MS = 24L * 60 * 60 * 1000;
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    private EnergyPeriod() {
    }

    /** Начало периода: 00:00 первого выбранного дня. */
    public static Calendar from(long firstDayUtc, TimeZone zone) {
        return startOfDay(firstDayUtc, zone);
    }

    /** Конец периода: 00:00 дня после последнего выбранного, ведь период в API — [from, to). */
    public static Calendar to(long lastDayUtc, TimeZone zone) {
        Calendar end = startOfDay(lastDayUtc, zone);
        end.add(Calendar.DAY_OF_YEAR, 1);
        return end;
    }

    /** Сколько дней выбрано, включая первый и последний. */
    public static int dayCount(long firstDayUtc, long lastDayUtc) {
        return (int) ((lastDayUtc - firstDayUtc) / DAY_MS) + 1;
    }

    /** Размер интервала графика: {@code hour} или {@code day}, как в docs/api.md. */
    public static String bucket(int dayCount) {
        return dayCount <= MAX_HOURLY_DAYS ? "hour" : "day";
    }

    /** Подпись кнопки: «12.12.2026» или «05.12.2026 – 13.12.2026». */
    public static String label(long firstDayUtc, long lastDayUtc) {
        SimpleDateFormat format = new SimpleDateFormat("dd.MM.yyyy", Locale.ROOT);
        format.setTimeZone(UTC);
        String first = format.format(firstDayUtc);
        if (dayCount(firstDayUtc, lastDayUtc) == 1) {
            return first;
        }
        return first + " – " + format.format(lastDayUtc);
    }

    private static Calendar startOfDay(long dayUtc, TimeZone zone) {
        Calendar utcDay = Calendar.getInstance(UTC);
        utcDay.setTimeInMillis(dayUtc);

        Calendar local = Calendar.getInstance(zone);
        local.clear();
        local.set(utcDay.get(Calendar.YEAR), utcDay.get(Calendar.MONTH),
                utcDay.get(Calendar.DAY_OF_MONTH), 0, 0, 0);
        return local;
    }
}

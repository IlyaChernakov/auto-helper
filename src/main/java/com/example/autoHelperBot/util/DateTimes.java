package com.example.autoHelperBot.util;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

/**
 * Единая точка форматирования даты и времени.
 */
public final class DateTimes {

    /** Формат «человеческого» времени: используется в ответах бота и в БД. */
    public static final String LOCAL_PATTERN = "dd-MM-yyyy HH:mm:ss";

    /** Формат времени события OBD: ISO-подобный, удобен для сортировки. */
    public static final String OBD_PATTERN = "yyyy-MM-dd HH:mm:ss";

    private final ZoneId zone;
    private final DateTimeFormatter localFormatter;
    private final DateTimeFormatter obdFormatter;

    /**
     * @param zone часовой пояс, в котором отображается время
     */
    public DateTimes(ZoneId zone) {
        this.zone = Objects.requireNonNull(zone, "zone");
        this.localFormatter = DateTimeFormatter.ofPattern(LOCAL_PATTERN).withZone(zone);
        this.obdFormatter = DateTimeFormatter.ofPattern(OBD_PATTERN).withZone(zone);
    }

    /**
     * Текущее время в формате {@value #LOCAL_PATTERN}.
     *
     * @return отформатированное текущее время
     */
    public String now() {
        return localFormatter.format(Instant.now());
    }

    /**
     * Преобразует Unix-timestamp события OBD в читаемое время.
     *
     * @param epochSecond секунды с 1970-01-01 UTC
     * @return время в формате {@value #OBD_PATTERN} в настроенном поясе
     */
    public String fromEpochSecond(long epochSecond) {
        return obdFormatter.format(Instant.ofEpochSecond(epochSecond));
    }

    /** @return часовой пояс, с которым работает форматтер. */
    public ZoneId zone() {
        return zone;
    }
}

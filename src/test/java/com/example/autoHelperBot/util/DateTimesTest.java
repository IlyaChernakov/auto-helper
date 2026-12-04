package com.example.autoHelperBot.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Проверяет единый форматтер даты и времени.
 *
 * <p>Раньше форматирование было продублировано в двух классах, а часовой пояс
 * {@code Asia/Barnaul} зашит строкой. Тест фиксирует ожидаемое поведение,
 * чтобы при будущих правках форматы не разъехались.
 */
class DateTimesTest {

    /** 2024-01-01T00:00:00Z в секундах Unix-эпохи. */
    private static final long EPOCH_2024_01_01 = 1_704_067_200L;

    @Test
    @DisplayName("now() отдаёт время в формате dd-MM-yyyy HH:mm:ss")
    void nowUsesExpectedPattern() {
        DateTimes dateTimes = new DateTimes(ZoneId.of("Asia/Barnaul"));

        assertThat(dateTimes.now()).matches("\\d{2}-\\d{2}-\\d{4} \\d{2}:\\d{2}:\\d{2}");
    }

    @Test
    @DisplayName("fromEpochSecond использует UTC, если пояс UTC")
    void convertsEpochSecondsInUtc() {
        DateTimes dateTimes = new DateTimes(ZoneOffset.UTC);

        assertThat(dateTimes.fromEpochSecond(EPOCH_2024_01_01))
                .isEqualTo("2024-01-01 00:00:00");
    }

    @Test
    @DisplayName("fromEpochSecond учитывает настроенный часовой пояс (UTC+7)")
    void convertsEpochSecondsInConfiguredZone() {
        DateTimes dateTimes = new DateTimes(ZoneId.of("Asia/Barnaul"));

        assertThat(dateTimes.fromEpochSecond(EPOCH_2024_01_01))
                .isEqualTo("2024-01-01 07:00:00");
    }

    @Test
    @DisplayName("Часовой пояс доступен вызывающему коду")
    void exposesZone() {
        DateTimes dateTimes = new DateTimes(ZoneId.of("Europe/Moscow"));

        assertThat(dateTimes.zone()).isEqualTo(ZoneId.of("Europe/Moscow"));
    }
}

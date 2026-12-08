package com.example.autoHelperBot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Общие настройки приложения (префикс {@code app.*}).
 * @param dbPath        путь к файлу SQLite (каталог создаётся автоматически)
 * @param mileageCheck  параметры периодической проверки пробега
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(String dbPath, MileageCheck mileageCheck) {

    /** Значения по умолчанию, если ключи в конфигурации отсутствуют. */
    private static final String DEFAULT_DB_PATH = "data/auto_helper.db";

    public AppProperties {
        dbPath = dbPath == null || dbPath.isBlank() ? DEFAULT_DB_PATH : dbPath.trim();
        if (mileageCheck == null) {
            mileageCheck = new MileageCheck(null, null);
        }
    }

    /**
     * Параметры планировщика проверки пробега.
     * @param initialDelayMs пауза после старта перед первой проверкой, мс
     * @param periodMs       интервал между проверками, мс
     */
    public record MileageCheck(Long initialDelayMs, Long periodMs) {

        /** 10 минут — даём приложению подняться перед первой проверкой. */
        private static final long DEFAULT_INITIAL_DELAY_MS = 600_000L;
        /** 1 час — прежний интервал планировщика. */
        private static final long DEFAULT_PERIOD_MS = 3_600_000L;

        public MileageCheck {
            initialDelayMs = initialDelayMs == null || initialDelayMs < 0
                    ? DEFAULT_INITIAL_DELAY_MS : initialDelayMs;
            periodMs = periodMs == null || periodMs <= 0
                    ? DEFAULT_PERIOD_MS : periodMs;
        }
    }
}

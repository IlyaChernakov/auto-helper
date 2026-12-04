package com.example.autoHelperBot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Общие настройки приложения (префикс {@code app.*}).
 *
 * <p>Путь к БД раньше был зашит как {@code "src/main/db_auto_helper.db"} —
 * путь относительно текущего рабочего каталога, который не работает при
 * запуске из jar или на сервере. Теперь путь задаётся конфигурацией.
 *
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
     *
     * <p>Раньше интервал был зашит вызовом
     * {@code scheduleApiCallAtFixedRate(0, 1, TimeUnit.HOURS)}, причём первая
     * проверка шла с нулевой задержкой — ещё до того, как приложение
     * и сетевое окружение были готовы.
     *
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

package com.example.autoHelperBot.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Проверяет связывание внешней конфигурации с типизированными классами настроек.
 *
 * <p>Это важный тест для refactoring-а: именно имена ключей в
 * {@code application.properties} и {@code @ConfigurationProperties}-записях
 * должны совпадать. Ошибка в имени ключа не ломает компиляцию, но приводит
 * к {@code null} в рантайме — такой тест ловит её сразу.
 *
 * <p>Используется {@link Binder} напрямую, без поднятия Spring-контекста:
 * тест быстрый и не пытается запустить Telegram-бота (для которого нужны
 * реальные секреты).
 */
class PropertiesBindingTest {

    /**
     * Связывает плоский набор свойств с неизменяемым объектом конфигурации.
     *
     * @param prefix префикс свойств, например {@code starline}
     * @param type   тип результирующего объекта
     * @param values набор свойств «ключ → значение»
     * @param <T>    тип результата
     * @return заполненный объект конфигурации
     */
    private static <T> T bind(String prefix, Class<T> type, Map<String, String> values) {
        Binder binder = new Binder(new MapConfigurationPropertySource(values));
        return binder.bind(prefix, Bindable.of(type))
                .orElseThrow(() -> new AssertionError(
                        "Не удалось связать свойства с " + type.getSimpleName()
                                + " — проверьте имена ключей"));
    }

    @Test
    @DisplayName("starline.* связывается во все поля StarlineProperties")
    void bindsStarlineProperties() {
        StarlineProperties properties = bind("starline", StarlineProperties.class, Map.of(
                "starline.app-id", "app-1",
                "starline.app-secret", "secret-1",
                "starline.user-email", "user@example.com",
                "starline.user-pass", "pass-hash",
                "starline.user-id", "42",
                "starline.device-id", "device-1",
                "starline.user-ip", "10.0.0.1",
                "starline.zone-id", "Europe/Moscow"));

        assertThat(properties.appId()).isEqualTo("app-1");
        assertThat(properties.appSecret()).isEqualTo("secret-1");
        assertThat(properties.userEmail()).isEqualTo("user@example.com");
        assertThat(properties.userPass()).isEqualTo("pass-hash");
        assertThat(properties.userId()).isEqualTo("42");
        assertThat(properties.deviceId()).isEqualTo("device-1");
        assertThat(properties.userIp()).isEqualTo("10.0.0.1");
        assertThat(properties.zoneId()).isEqualTo("Europe/Moscow");
        assertThat(properties.missingRequired()).isEmpty();
    }

    @Test
    @DisplayName("Незаполненные секреты Starline приводят к пустым строкам и списку проблем")
    void starlineDefaultsAreSafeAndReported() {
        // Достаточно одного ключа, чтобы Binder создал объект.
        StarlineProperties properties = bind("starline", StarlineProperties.class, Map.of(
                "starline.app-id", ""));

        assertThat(properties.appId()).isEmpty();
        assertThat(properties.zoneId()).isEqualTo("Asia/Barnaul");
        assertThat(properties.missingRequired())
                .contains("starline.app-secret (STARLINE_APP_SECRET)",
                        "starline.user-email (STARLINE_USER_EMAIL)",
                        "starline.user-pass (STARLINE_USER_PASS)",
                        "starline.device-id (STARLINE_DEVICE_ID)");
    }

    @Test
    @DisplayName("app.* с вложенным mileage-check связывается корректно")
    void bindsAppProperties() {
        AppProperties properties = bind("app", AppProperties.class, Map.of(
                "app.db-path", "var/test.db",
                "app.mileage-check.initial-delay-ms", "1500",
                "app.mileage-check.period-ms", "2500"));

        assertThat(properties.dbPath()).isEqualTo("var/test.db");
        assertThat(properties.mileageCheck().initialDelayMs()).isEqualTo(1500L);
        assertThat(properties.mileageCheck().periodMs()).isEqualTo(2500L);
    }

    @Test
    @DisplayName("У app.* есть безопасные значения по умолчанию")
    void appPropertiesHaveDefaults() {
        AppProperties properties = bind("app", AppProperties.class, Map.of("app.db-path", ""));

        assertThat(properties.dbPath()).isEqualTo("data/auto_helper.db");
        assertThat(properties.mileageCheck().initialDelayMs()).isEqualTo(600_000L);
        assertThat(properties.mileageCheck().periodMs()).isEqualTo(3_600_000L);
    }

    @Test
    @DisplayName("Некорректный период планировщика заменяется значением по умолчанию")
    void invalidPeriodFallsBackToDefault() {
        AppProperties properties = bind("app", AppProperties.class, Map.of(
                "app.db-path", "data/test.db",
                "app.mileage-check.period-ms", "0"));

        assertThat(properties.mileageCheck().periodMs()).isEqualTo(3_600_000L);
    }

    @Test
    @DisplayName("telegram.allowed-chat-ids разбирается и мусор игнорируется")
    void parsesAllowedChatIds() {
        TelegramProperties properties = bind("telegram", TelegramProperties.class, Map.of(
                "telegram.notify-chat-id", "-100500",
                "telegram.allowed-chat-ids", " 1, 2 , не-число ,3"));

        assertThat(properties.notifyChatId()).isEqualTo("-100500");
        assertThat(properties.hasNotifyChatId()).isTrue();
        assertThat(properties.parsedAllowedChatIds()).containsExactly(1L, 2L, 3L);
    }

    @Test
    @DisplayName("Пустой список allowed-chat-ids означает «доступ всем»")
    void emptyAllowedChatIdsMeansOpenAccess() {
        TelegramProperties properties = bind("telegram", TelegramProperties.class, Map.of(
                "telegram.allowed-chat-ids", ""));

        assertThat(properties.parsedAllowedChatIds()).isEmpty();
        assertThat(properties.hasNotifyChatId()).isFalse();
    }

    @Test
    @DisplayName("bot.* связывается, пустой токен считается незаданным")
    void bindsBotProperties() {
        BotProperties empty = bind("bot", BotProperties.class, Map.of("bot.token", ""));
        assertThat(empty.hasToken()).isFalse();

        BotProperties filled = bind("bot", BotProperties.class, Map.of(
                "bot.name", "AutoHelperQashqaiBot",
                "bot.token", "123:ABC"));
        assertThat(filled.name()).isEqualTo("AutoHelperQashqaiBot");
        assertThat(filled.hasToken()).isTrue();
    }
}

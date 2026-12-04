package com.example.autoHelperBot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Настройки Telegram-бота (префикс {@code bot.*}).
 *
 * <p>Раньше эти значения лежали в {@code @Value}-полях класса {@code BotConfig},
 * а токен — открытым текстом в {@code application.properties}. Теперь это
 * типизированный неизменяемый объект, который Spring Boot заполняет из
 * внешней конфигурации (переменные окружения / local-профиль / секреты CI).
 *
 * <p>Класс регистрируется автоматически благодаря
 * {@code @ConfigurationPropertiesScan} на главном классе приложения.
 *
 * @param name  имя бота в Telegram ({@code @username} без символа {@code @})
 * @param token токен от @BotFather; в репозитории всегда пустой
 */
@ConfigurationProperties(prefix = "bot")
public record BotProperties(String name, String token) {

    /**
     * Защитная нормализация: если переменные не заданы, Spring подставит
     * {@code null}, а не пустую строку — приводим к пустой строке, чтобы
     * вызывающий код не проверял два состояния.
     */
    public BotProperties {
        name = name == null ? "" : name.trim();
        token = token == null ? "" : token.trim();
    }

    /** @return {@code true}, если токен задан (то есть бота можно запускать). */
    public boolean hasToken() {
        return !token.isEmpty();
    }
}

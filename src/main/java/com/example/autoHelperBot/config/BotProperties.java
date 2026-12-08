package com.example.autoHelperBot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Настройки Telegram-бота (префикс {@code bot.*}).
 *
 * @param name  имя бота в Telegram ({@code @username} без символа {@code @})
 * @param token токен от @BotFather; в репозитории всегда пустой
 */
@ConfigurationProperties(prefix = "bot")
public record BotProperties(String name, String token) {

    public BotProperties {
        name = name == null ? "" : name.trim();
        token = token == null ? "" : token.trim();
    }

    /** @return {@code true}, если токен задан (то есть бота можно запускать). */
    public boolean hasToken() {
        return !token.isEmpty();
    }
}

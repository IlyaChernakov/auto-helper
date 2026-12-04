package com.example.autoHelperBot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Настройки уведомлений и доступа Telegram (префикс {@code telegram.*}).
 *
 * <p>Раньше chat_id группы для напоминаний был зашит строковой константой
 * прямо в {@code Scheduler}, то есть поменять его без пересборки проекта
 * было нельзя.
 *
 * @param notifyChatId   чат, куда планировщик отправляет напоминания о замене масла
 * @param allowedChatIds необязательный «белый список» chat_id через запятую;
 *                       пустое значение означает «отвечать всем» (старое поведение)
 */
@ConfigurationProperties(prefix = "telegram")
public record TelegramProperties(String notifyChatId, String allowedChatIds) {

    public TelegramProperties {
        notifyChatId = notifyChatId == null ? "" : notifyChatId.trim();
        allowedChatIds = allowedChatIds == null ? "" : allowedChatIds.trim();
    }

    /**
     * Разбирает «белый список» chat_id в множество чисел.
     *
     * <p>Нечисловые элементы пропускаются: конфиг не должен ронять приложение
     * из-за лишней запятой или пробела.
     *
     * @return неизменяемое множество разрешённых chat_id (пустое — без ограничений)
     */
    public Set<Long> parsedAllowedChatIds() {
        if (allowedChatIds.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (String part : allowedChatIds.split(",")) {
            String value = part.trim();
            if (value.isEmpty()) {
                continue;
            }
            try {
                ids.add(Long.parseLong(value));
            } catch (NumberFormatException ignored) {
                // Мусор в конфиге не должен ломать запуск — просто игнорируем.
            }
        }
        return Collections.unmodifiableSet(ids);
    }

    /** @return {@code true}, если чат для напоминаний задан. */
    public boolean hasNotifyChatId() {
        return !notifyChatId.isEmpty();
    }
}

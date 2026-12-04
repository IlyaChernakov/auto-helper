package com.example.autoHelperBot.config;

import com.example.autoHelperBot.service.TelegramBot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.TelegramBotsApi;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.updatesreceivers.DefaultBotSession;

import java.util.ArrayList;
import java.util.List;

/**
 * Регистрирует long-polling бота в Telegram при старте приложения.
 *
 * <p><b>Что изменилось:</b>
 * <ol>
 *   <li>Событие {@code ContextRefreshedEvent} заменено на
 *       {@link ApplicationReadyEvent}. {@code ContextRefreshedEvent} может
 *       прийти несколько раз (например, при обновлении контекста) — тогда бот
 *       регистрировался повторно. Кроме того, оно наступает до полной
 *       готовности приложения.</li>
 *   <li>Добавлена проверка конфигурации <b>до</b> сетевого вызова: если токен
 *       или доступы Starline не заданы, приложение падает сразу с понятным
 *       списком незаполненных ключей, а не с ошибкой 401 внутри обработчика
 *       команды.</li>
 *   <li>Ошибка регистрации логируется с контекстом и пробрасывается дальше —
 *       процесс завершается с ненулевым кодом, и супервизор (systemd/docker)
 *       может его перезапустить. Раньше бросался «голый»
 *       {@code RuntimeException(e)} без сообщения.</li>
 * </ol>
 */
@Component
public class BotInitializer {

    private static final Logger log = LoggerFactory.getLogger(BotInitializer.class);

    private final TelegramBot telegramBot;
    private final BotProperties botProperties;
    private final StarlineProperties starlineProperties;
    private final TelegramProperties telegramProperties;

    public BotInitializer(TelegramBot telegramBot,
                          BotProperties botProperties,
                          StarlineProperties starlineProperties,
                          TelegramProperties telegramProperties) {
        this.telegramBot = telegramBot;
        this.botProperties = botProperties;
        this.starlineProperties = starlineProperties;
        this.telegramProperties = telegramProperties;
    }

    /**
     * Вызывается, когда Spring-контекст полностью поднят.
     *
     * @throws IllegalStateException если конфигурация неполная или Telegram
     *                               не принял регистрацию бота
     */
    @EventListener(ApplicationReadyEvent.class)
    public void registerBot() {
        validateConfiguration();

        try {
            TelegramBotsApi botsApi = new TelegramBotsApi(DefaultBotSession.class);
            botsApi.registerBot(telegramBot);
            log.info("Бот '{}' зарегистрирован, режим: long polling", botProperties.name());
        } catch (TelegramApiException e) {
            log.error("Не удалось зарегистрировать бота '{}' в Telegram", botProperties.name(), e);
            throw new IllegalStateException("Регистрация Telegram-бота не удалась. "
                    + "Проверьте BOT_TOKEN и доступность api.telegram.org.", e);
        }
    }

    /**
     * Проверяет обязательные настройки и падает с перечнем проблем.
     *
     * <p>Напоминания о замене масла — необязательная функция: если
     * {@code telegram.notify-chat-id} не задан, бот продолжает отвечать на
     * команды, но планировщик только пишет предупреждение в лог.
     */
    private void validateConfiguration() {
        List<String> problems = new ArrayList<>();

        if (!botProperties.hasToken()) {
            problems.add("bot.token (BOT_TOKEN) — токен от @BotFather не задан");
        }
        problems.addAll(starlineProperties.missingRequired());

        if (!problems.isEmpty()) {
            throw new IllegalStateException(
                    "Неполная конфигурация auto-helper. Заполните переменные окружения "
                            + "или src/main/resources/application-local.properties "
                            + "(шаблон — .env.example, инструкция — docs/SECRETS.md):\n  - "
                            + String.join("\n  - ", problems));
        }

        if (!telegramProperties.hasNotifyChatId()) {
            log.warn("telegram.notify-chat-id не задан: напоминания о замене масла "
                    + "отправляться не будут, команды бота работают");
        }
        log.info("Конфигурация проверена: бот '{}', устройство Starline '{}', часовой пояс '{}'",
                botProperties.name(), starlineProperties.deviceId(), starlineProperties.zoneId());
    }
}

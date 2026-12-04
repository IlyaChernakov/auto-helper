package com.example.autoHelperBot.service;

import com.example.autoHelperBot.config.TelegramProperties;
import com.example.autoHelperBot.exception.StarlineApiException;
import com.example.autoHelperBot.specs.SQLiteHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Планировщик: раз в час сверяет текущий пробег с сохранёнными порогами
 * замены масла и присылает напоминание в Telegram.
 */
@Component
public class Scheduler {

    private static final Logger log = LoggerFactory.getLogger(Scheduler.class);

    /** Ключ для запоминания последнего отправленного порога по двигателю. */
    private static final String ENGINE = "engine";
    /** Ключ для запоминания последнего отправленного порога по АКПП. */
    private static final String TRANSMISSION = "transmission";

    private final ApiStarline apiStarline;
    private final SQLiteHelper dbHelper;
    private final TelegramBot telegramBot;
    private final TelegramProperties telegramProperties;

    /**
     * Последние пороги, по которым уже отправлено уведомление.
     *
     * <p>Защита от «спама»: пока порог не изменится, повторные проверки
     * не отправляют сообщение. {@link ConcurrentHashMap} — на случай, если
     * Spring когда-нибудь запустит задачи в нескольких потоках.
     */
    private final Map<String, Integer> notifiedThresholds = new ConcurrentHashMap<>();

    public Scheduler(ApiStarline apiStarline,
                     SQLiteHelper dbHelper,
                     TelegramBot telegramBot,
                     TelegramProperties telegramProperties) {
        this.apiStarline = apiStarline;
        this.dbHelper = dbHelper;
        this.telegramBot = telegramBot;
        this.telegramProperties = telegramProperties;
    }

    /**
     * Точка входа планировщика.
     */
    @Scheduled(
            initialDelayString = "${app.mileage-check.initial-delay-ms:600000}",
            fixedDelayString = "${app.mileage-check.period-ms:3600000}")
    public void checkMileageThresholds() {
        Long chatId = resolveNotifyChatId();
        if (chatId == null) {
            return;
        }

        int currentMileage;
        try {
            currentMileage = apiStarline.getMileage();
        } catch (StarlineApiException e) {
            // Планировщик не должен «умирать» из-за временной недоступности API:
            // логируем и ждём следующего запуска.
            log.error("Проверка порогов пропущена: не удалось получить пробег", e);
            return;
        }

        log.info("Проверка порогов замены масла. Текущий пробег: {} км", currentMileage);
        checkThreshold(
                ENGINE, "двигателе",
                dbHelper::selectLatestEngineThreshold,
                currentMileage, chatId);
        checkThreshold(
                TRANSMISSION, "коробке",
                dbHelper::selectLatestTransmissionThreshold,
                currentMileage, chatId);
    }

    /**
     * Проверяет один порог и при необходимости отправляет напоминание.
     *
     * @param key             технический ключ порога (для дедупликации)
     * @param label           падежная форма узла: «в двигателе», «в коробке»
     * @param thresholdSource поставщик сохранённого порога
     * @param currentMileage  текущий пробег
     * @param chatId          чат для уведомления
     */
    private void checkThreshold(String key,
                                String label,
                                Supplier<OptionalInt> thresholdSource,
                                int currentMileage,
                                long chatId) {
        OptionalInt threshold = thresholdSource.get();
        if (threshold.isEmpty()) {
            // Порог ещё не задавали — сравнивать не с чем.
            log.debug("Порог для '{}' не задан — проверка пропущена", key);
            return;
        }

        int thresholdMileage = threshold.getAsInt();
        if (currentMileage < thresholdMileage) {
            return;
        }
        // Уведомляем один раз на порог: повторный запуск с тем же значением
        // не должен снова слать сообщение.
        if (Objects.equals(notifiedThresholds.get(key), thresholdMileage)) {
            log.debug("Уведомление по '{}' уже отправлено для порога {} км", key, thresholdMileage);
            return;
        }
        notifiedThresholds.put(key, thresholdMileage);

        String message = "Пора менять масло в " + label + "."
                + "\nТекущий пробег: " + currentMileage + " км."
                + "\nЗамена запланирована на " + thresholdMileage + " км.";
        log.info("Отправляем напоминание в чат {}: порог '{}' {} км достигнут",
                chatId, key, thresholdMileage);
        telegramBot.sendMessage(chatId, message);
    }

    /**
     * Читает и валидирует chat_id для уведомлений.
     *
     * @return id чата либо {@code null}, если уведомления не настроены
     */
    private Long resolveNotifyChatId() {
        if (!telegramProperties.hasNotifyChatId()) {
            log.warn("telegram.notify-chat-id не задан — напоминания о замене масла отключены");
            return null;
        }
        try {
            return Long.parseLong(telegramProperties.notifyChatId());
        } catch (NumberFormatException e) {
            log.error("telegram.notify-chat-id='{}' не является числом — напоминания отключены",
                    telegramProperties.notifyChatId(), e);
            return null;
        }
    }
}

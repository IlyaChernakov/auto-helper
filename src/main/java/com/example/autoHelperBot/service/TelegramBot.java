package com.example.autoHelperBot.service;

import com.example.autoHelperBot.config.BotProperties;
import com.example.autoHelperBot.config.TelegramProperties;
import com.example.autoHelperBot.exception.DatabaseException;
import com.example.autoHelperBot.exception.StarlineApiException;
import com.example.autoHelperBot.service.ApiStarline.ObdError;
import com.example.autoHelperBot.specs.Constants;
import com.example.autoHelperBot.specs.SQLiteHelper;
import com.example.autoHelperBot.specs.SQLiteHelper.RequestRecord;
import com.example.autoHelperBot.util.DateTimes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.bots.TelegramLongPollingBot;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Chat;
import org.telegram.telegrambots.meta.api.objects.Message;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.util.List;
import java.util.Set;

/**
 * Telegram-бот: принимает сообщения (long polling) и маршрутизирует команды.
 *
 * <p><b>Что изменилось по сравнению с исходной версией:</b>
 * <ol>
 *   <li>Конфигурация внедряется через {@link BotProperties} /
 *       {@link TelegramProperties} вместо {@code @Value}-полей в {@code BotConfig}.
 *       Токен передаётся в {@code super(token)} — это рекомендованный способ в
 *       telegrambots 6.x (переопределение {@code getBotToken()} устарело).</li>
 *   <li>Дублирование веток «команда по умолчанию» и «обычное сообщение»
 *       устранено: {@link #handleMessage} возвращает текст ответа, а отправка
 *       выполняется в одном месте.</li>
 *   <li>Ошибки больше не проглатываются молча. Раньше было
 *       {@code catch (TelegramApiException ignored) {}} и импорт
 *       {@code org.springframework.expression.ParseException} — не тот класс
 *       исключения. Теперь сбой логируется и пользователь получает понятный
 *       ответ, а не тишину.</li>
 *   <li>Добавлен необязательный «белый список» чатов
 *       ({@code telegram.allowed-chat-ids}). Пустой список — прежнее поведение
 *       «доступ всем».</li>
 *   <li>Слишком длинные ответы (например, длинный список ошибок OBD) обрезаются
 *       до лимита Telegram в {@value Constants#TELEGRAM_MAX_MESSAGE_LENGTH}
 *       символов — иначе {@code execute} падал и пользователь не получал ничего.</li>
 *   <li>Время формирования ответа берётся из {@link DateTimes}, а не из
 *       продублированного локального метода с зашитым часовым поясом.</li>
 * </ol>
 */
@Component
public class TelegramBot extends TelegramLongPollingBot {

    private static final Logger log = LoggerFactory.getLogger(TelegramBot.class);

    /** Символ, который Telegram добавляет к команде в группах: {@code /cmd@BotName}. */
    private static final char COMMAND_MENTION_SEPARATOR = '@';

    private final BotProperties botProperties;
    private final TelegramProperties telegramProperties;
    private final SQLiteHelper dbHelper;
    private final ApiStarline apiStarline;
    private final DateTimes dateTimes;

    /** Пустой набор означает «без ограничений» (прежнее поведение). */
    private final Set<Long> allowedChatIds;

    public TelegramBot(BotProperties botProperties,
                       TelegramProperties telegramProperties,
                       SQLiteHelper dbHelper,
                       ApiStarline apiStarline,
                       DateTimes dateTimes) {
        // Токен передаём в родительский конструктор: с версии 6.x это штатный
        // способ, а переопределение getBotToken() помечено как устаревшее.
        super(botProperties.token());
        this.botProperties = botProperties;
        this.telegramProperties = telegramProperties;
        this.dbHelper = dbHelper;
        this.apiStarline = apiStarline;
        this.dateTimes = dateTimes;
        this.allowedChatIds = telegramProperties.parsedAllowedChatIds();
    }

    @Override
    public String getBotUsername() {
        return botProperties.name();
    }

    /**
     * Обрабатывает входящее обновление.
     *
     * <p>Метод не бросает исключений наружу: любая ошибка должна превратиться
     * в понятное сообщение пользователю и запись в лог, иначе библиотека
     * просто сбросит обновление и диалог «зависнет».
     *
     * @param update обновление от Telegram
     */
    @Override
    public void onUpdateReceived(Update update) {
        // Игнорируем всё, кроме текстовых сообщений (редактирования, фото и т.п.).
        if (update == null || !update.hasMessage() || !update.getMessage().hasText()) {
            return;
        }

        Message message = update.getMessage();
        long chatId = message.getChatId();
        String text = message.getText().trim();
        if (text.isEmpty()) {
            return;
        }

        if (!isChatAllowed(chatId)) {
            log.warn("Отклонено сообщение из неразрешённого чата {}: {}", chatId, text);
            sendMessage(chatId, "Нет доступа к этому боту.\nВаш chat_id: " + chatId);
            return;
        }

        String reply;
        try {
            reply = handleMessage(message, text);
        } catch (StarlineApiException e) {
            // Внешний сервис недоступен — это ожидаемая ситуация, не «внутренняя ошибка».
            log.error("Ошибка Starline при обработке сообщения '{}'", text, e);
            reply = "Не удалось получить данные от Starline.\nПричина: " + e.getMessage();
        } catch (DatabaseException e) {
            log.error("Ошибка БД при обработке сообщения '{}'", text, e);
            reply = "Ошибка базы данных. Попробуйте позже.";
        } catch (RuntimeException e) {
            log.error("Непредвиденная ошибка при обработке сообщения '{}'", text, e);
            reply = "Внутренняя ошибка. Попробуйте позже.";
        }

        if (reply != null && !reply.isBlank()) {
            sendMessage(chatId, reply);
        }
    }

    /**
     * Разбирает сообщение и формирует текст ответа.
     *
     * @param message исходное сообщение
     * @param text    текст сообщения без пробелов по краям
     * @return ответ пользователю (может быть пустым — тогда ничего не отправляем)
     */
    private String handleMessage(Message message, String text) {
        long chatId = message.getChatId();
        String userName = resolveUserName(message);

        // Обычный текст (не команда): логируем и вежливо объясняем, что делать.
        if (!text.startsWith("/")) {
            recordRequest(userName, "сообщение: \"" + text + "\"");
            return unknownMessageResponse(text);
        }

        // Отделяем команду от аргумента: "/engine 5000" -> "/engine" + "5000".
        String command = text.split("\\s+", 2)[0];
        String argument = text.length() > command.length()
                ? text.substring(command.length()).trim()
                : "";

        // В групповых чатах команда приходит как "/engine@AutoHelperQashqaiBot".
        int mentionIndex = command.indexOf(COMMAND_MENTION_SEPARATOR);
        if (mentionIndex > 0) {
            command = command.substring(0, mentionIndex);
        }

        return switch (command) {
            case "/start" -> {
                recordRequest(userName, "start");
                yield startCommandReceived(message);
            }
            case "/mileage" -> {
                recordRequest(userName, "mileage");
                yield mileageCommandReceived();
            }
            case "/engine" -> {
                recordRequest(userName, "engine");
                yield thresholdCommandReceived(chatId, argument, true);
            }
            case "/trans" -> {
                recordRequest(userName, "trans");
                yield thresholdCommandReceived(chatId, argument, false);
            }
            case "/errors" -> {
                recordRequest(userName, "errors");
                yield errorsCommandReceived();
            }
            case "/requests" -> {
                recordRequest(userName, "requests");
                yield requestsCommandReceived();
            }
            default -> {
                // Неизвестная команда — ведём себя как с обычным текстом.
                recordRequest(userName, "сообщение: \"" + text + "\"");
                yield unknownMessageResponse(text);
            }
        };
    }

    // -----------------------------------------------------------------------
    //  Обработчики команд
    // -----------------------------------------------------------------------

    /**
     * Команда {@code /start}: приветствие и список возможностей.
     *
     * @param message сообщение (нужно для имени пользователя)
     * @return текст приветствия
     */
    private String startCommandReceived(Message message) {
        String name = resolveDisplayName(message);
        return "Привет " + name + "!\n"
                + "\n"
                + "Доступные команды:\n"
                + "/start - доступные команды\n"
                + "\n"
                + "/mileage - получить текущий пробег\n"
                + "\n"
                + "/engine - зафиксировать текущий пробег и установить километраж до следующей замены масла в двигателе\n"
                + "\n"
                + "/trans - зафиксировать текущий пробег и установить километраж до следующей замены масла в АКПП\n"
                + "\n"
                + "/errors - получить ошибки\n"
                + "\n"
                + "/requests - получить 5 последних запросов\n";
    }

    /**
     * Команда {@code /mileage}: текущий пробег из Starline.
     *
     * @return ответ с пробегом
     */
    private String mileageCommandReceived() {
        int mileage = apiStarline.getMileage();
        return "текущий пробег " + mileage + " км";
    }

    /**
     * Команды {@code /engine} и {@code /trans}: фиксируют текущий пробег и
     * сохраняют порог, при достижении которого нужно менять масло.
     *
     * @param chatId    чат (для логов/будущих сценариев)
     * @param argument  аргумент команды — интервал в километрах
     * @param isEngine  {@code true} — двигатель, {@code false} — АКПП
     * @return ответ пользователю
     */
    private String thresholdCommandReceived(long chatId, String argument, boolean isEngine) {
        String unit = isEngine ? "двигателе" : "АКПП";
        if (!isPositiveInteger(argument)) {
            // Раньше принималось любое целое, включая 0 и отрицательные значения,
            // что давало бессмысленный «порог» в прошлом.
            return "Ошибка: аргумент должен быть положительным целым числом километров.\n"
                    + "Пример: " + (isEngine ? "/engine 8000" : "/trans 60000");
        }

        int intervalKm = Integer.parseInt(argument);
        int currentMileage = apiStarline.getMileage();
        int thresholdMileage = currentMileage + intervalKm;
        String now = dateTimes.now();

        if (isEngine) {
            dbHelper.insertEngine(String.valueOf(currentMileage), String.valueOf(thresholdMileage), now);
        } else {
            dbHelper.insertTransmission(String.valueOf(currentMileage), String.valueOf(thresholdMileage), now);
        }
        log.info("Чат {}: установлен интервал {} км для '{}' (текущий пробег {}, порог {})",
                chatId, intervalKm, unit, currentMileage, thresholdMileage);

        return "Значение " + intervalKm + " км до следующей замены масла в " + unit
                + " установлено. Замена при достижении " + thresholdMileage + " км.";
    }

    /**
     * Команда {@code /errors}: ошибки OBD с описанием и временем.
     *
     * @return ответ со списком ошибок
     */
    private String errorsCommandReceived() {
        List<ObdError> errors = apiStarline.getErrors();
        if (errors.isEmpty()) {
            return "Ошибок нет";
        }
        StringBuilder answer = new StringBuilder("Список ошибок:\n\n");
        for (ObdError error : errors) {
            answer.append("Ошибка: ").append(error.description()).append('\n')
                    .append("Код: ").append(error.code()).append('\n')
                    .append("Время: ").append(error.formattedTime()).append("\n\n");
        }
        return answer.toString();
    }

    /**
     * Команда {@code /requests}: несколько последних обращений к боту.
     *
     * @return ответ с историей запросов
     */
    private String requestsCommandReceived() {
        List<RequestRecord> records = dbHelper.selectLastRequests(Constants.REQUESTS_HISTORY_LIMIT);
        if (records.isEmpty()) {
            return "Запросов пока нет";
        }
        StringBuilder answer = new StringBuilder();
        // Запрос вернул записи от новых к старым — разворачиваем,
        // чтобы пользователь читал историю в хронологическом порядке.
        for (int i = records.size() - 1; i >= 0; i--) {
            RequestRecord record = records.get(i);
            answer.append("№ ").append(record.id()).append(' ')
                    .append(record.userName()).append(' ')
                    .append(record.command()).append(' ')
                    .append(record.requestTime()).append('\n');
        }
        return answer.toString();
    }

    // -----------------------------------------------------------------------
    //  Отправка и вспомогательные методы
    // -----------------------------------------------------------------------

    /**
     * Отправляет текстовое сообщение в чат.
     *
     * <p>Метод публичный: его использует {@link Scheduler} для напоминаний,
     * поэтому отдельная копия HTTP-отправки с захардкоженным токеном
     * больше не нужна.
     *
     * @param chatId id чата
     * @param text   текст сообщения (автоматически обрезается до лимита Telegram)
     */
    public void sendMessage(long chatId, String text) {
        SendMessage message = new SendMessage();
        message.setChatId(String.valueOf(chatId));
        message.setText(limitLength(text));
        try {
            execute(message);
        } catch (TelegramApiException e) {
            // Раньше здесь стояло catch (TelegramApiException ignored) {},
            // из-за чего сбой отправки был невидим в логах.
            log.error("Не удалось отправить сообщение в чат {}", chatId, e);
        }
    }

    /**
     * Логирует обращение в БД.
     *
     * @param userName имя пользователя/группы
     * @param command  команда или текст сообщения
     */
    private void recordRequest(String userName, String command) {
        dbHelper.logRequest(userName, command, dateTimes.now());
    }

    /**
     * Проверяет, разрешён ли чат.
     *
     * @param chatId id чата
     * @return {@code true}, если список пуст (без ограничений) или чат в списке
     */
    private boolean isChatAllowed(long chatId) {
        return allowedChatIds.isEmpty() || allowedChatIds.contains(chatId);
    }

    /**
     * Формирует отображаемое имя отправителя.
     *
     * @param message сообщение
     * @return {@code @username}, «Группа <название>», имя или {@code chat:<id>}
     */
    private static String resolveUserName(Message message) {
        Chat chat = message.getChat();
        String username = chat.getUserName();
        if (username != null && !username.isBlank()) {
            return "@" + username;
        }
        String title = chat.getTitle();
        if (title != null && !title.isBlank()) {
            return "Группа " + title;
        }
        String firstName = chat.getFirstName();
        if (firstName != null && !firstName.isBlank()) {
            return firstName;
        }
        return "chat:" + chat.getId();
    }

    /**
     * Имя для приветствия в {@code /start}.
     *
     * @param message сообщение
     * @return имя пользователя или название группы/чата
     */
    private static String resolveDisplayName(Message message) {
        Chat chat = message.getChat();
        String firstName = chat.getFirstName();
        if (firstName != null && !firstName.isBlank()) {
            return firstName;
        }
        String title = chat.getTitle();
        if (title != null && !title.isBlank()) {
            return title;
        }
        return resolveUserName(message);
    }

    /**
     * Ответ на нераспознанное сообщение.
     *
     * @param text исходный текст
     * @return пояснение пользователю
     */
    private static String unknownMessageResponse(String text) {
        return "Я не знаю что такое \"" + text + "\" отправь команду из списка.";
    }

    /**
     * Обрезает текст до допустимой длины сообщения Telegram.
     *
     * @param text исходный текст
     * @return текст, который Telegram примет
     */
    private static String limitLength(String text) {
        if (text == null) {
            return "";
        }
        if (text.length() <= Constants.TELEGRAM_MAX_MESSAGE_LENGTH) {
            return text;
        }
        String suffix = "\n… (сообщение обрезано)";
        int cut = Constants.TELEGRAM_MAX_MESSAGE_LENGTH - suffix.length();
        return text.substring(0, cut) + suffix;
    }

    /**
     * Проверяет, что строка — положительное целое число.
     *
     * @param value проверяемая строка
     * @return {@code true}, если это целое &gt; 0
     */
    private static boolean isPositiveInteger(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        try {
            return Integer.parseInt(value.trim()) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}

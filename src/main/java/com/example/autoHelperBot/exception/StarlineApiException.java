package com.example.autoHelperBot.exception;

/**
 * Ошибка взаимодействия с API Starline (авторизация, сеть, неожиданный ответ).
 *
 * <p>Раньше все методы {@code ApiStarline} были помечены {@code @SneakyThrows}
 * и бросали «голый» {@code RuntimeException("Failed : HTTP error code : " + code)}
 * без контекста: было непонятно, какой именно запрос упал и почему.
 *
 * <p>Собственный тип исключения позволяет вызывающему коду отличать сбой
 * внешнего сервиса (нужно показать пользователю понятное сообщение) от
 * внутренней ошибки приложения.
 */
public class StarlineApiException extends RuntimeException {

    public StarlineApiException(String message) {
        super(message);
    }

    public StarlineApiException(String message, Throwable cause) {
        super(message, cause);
    }
}

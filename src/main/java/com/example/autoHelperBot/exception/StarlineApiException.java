package com.example.autoHelperBot.exception;

/**
 * Ошибка взаимодействия с API Starline (авторизация, сеть, неожиданный ответ).
 */
public class StarlineApiException extends RuntimeException {

    public StarlineApiException(String message) {
        super(message);
    }

    public StarlineApiException(String message, Throwable cause) {
        super(message, cause);
    }
}

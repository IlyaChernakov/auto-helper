package com.example.autoHelperBot.specs;

import java.util.List;

/**
 * Константы приложения
 */
public final class Constants {

    /** Утилитарный класс — создавать экземпляры не нужно. */
    private Constants() {
        throw new AssertionError("Утилитарный класс не предназначен для создания экземпляров");
    }

    /**
     * DDL-скрипты создания схемы.
     * <p>{@code IF NOT EXISTS} делает инициализацию идемпотентной.
     */
    public static final List<String> SCHEMA_DDL = List.of(
            """
            CREATE TABLE IF NOT EXISTS requests (
                id           INTEGER PRIMARY KEY AUTOINCREMENT,
                user_name    TEXT NOT NULL,
                command_bot  TEXT NOT NULL,
                request_time TEXT NOT NULL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS engine (
                id                 INTEGER PRIMARY KEY AUTOINCREMENT,
                oil_change_mileage TEXT NOT NULL,
                mileage_replacement TEXT NOT NULL,
                create_time        TEXT NOT NULL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS transmission (
                id                 INTEGER PRIMARY KEY AUTOINCREMENT,
                oil_change_mileage TEXT NOT NULL,
                mileage_replacement TEXT NOT NULL,
                create_time        TEXT NOT NULL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS errors (
                id          INTEGER PRIMARY KEY AUTOINCREMENT,
                code        TEXT NOT NULL,
                description TEXT NOT NULL,
                timestamp   TEXT NOT NULL,
                create_time TEXT NOT NULL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS admins (
                id          INTEGER PRIMARY KEY AUTOINCREMENT,
                name        TEXT NOT NULL,
                create_time TEXT NOT NULL
            )
            """
    );

    /**
     * Максимальная длина одного сообщения Telegram.
     */
    public static final int TELEGRAM_MAX_MESSAGE_LENGTH = 4096;

    /** Сколько последних запросов показывает команда {@code /requests}. */
    public static final int REQUESTS_HISTORY_LIMIT = 5;
}

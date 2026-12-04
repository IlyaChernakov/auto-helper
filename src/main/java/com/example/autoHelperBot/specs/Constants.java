package com.example.autoHelperBot.specs;

import java.util.List;

/**
 * Константы приложения: схема БД и «магические» значения.
 *
 * <p><b>Что изменилось.</b> Раньше здесь лежали не только константы, но и
 * <b>секреты</b>: {@code APP_SECRET}, {@code USER_PASS}, {@code USER_EMAIL},
 * {@code USER_ID}, {@code DEVICE_ID}. Они попадали в git и в скомпилированный
 * jar. Теперь секретов в исходниках нет вообще — они приходят из
 * конфигурации (см. {@code StarlineProperties} и {@code docs/SECRETS.md}).
 *
 * <p>Здесь остались только неизменяемые технические значения, которые
 * не являются секретами и не зависят от окружения.
 */
public final class Constants {

    /** Утилитарный класс — создавать экземпляры не нужно. */
    private Constants() {
        throw new AssertionError("Утилитарный класс не предназначен для создания экземпляров");
    }

    /**
     * DDL-скрипты создания схемы.
     *
     * <p><b>Почему это важно.</b> Раньше схема существовала только в файле
     * {@code src/main/db_auto_helper.db}, который был закоммичен в git.
     * Приложение нигде не создавало таблицы: на чистом окружении оно просто
     * молча падало на вставках (исключения глушились). Теперь {@code SQLiteHelper}
     * выполняет эти скрипты при старте, поэтому БД можно не хранить в
     * репозитории и она создаётся с нуля.
     *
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
     *
     * <p>Telegram отклоняет текст длиннее 4096 символов, а список ошибок OBD
     * может быть длинным. Ответ обрезается, чтобы пользователь получил хоть
     * что-то вместо тишины из-за ошибки API.
     */
    public static final int TELEGRAM_MAX_MESSAGE_LENGTH = 4096;

    /** Сколько последних запросов показывает команда {@code /requests}. */
    public static final int REQUESTS_HISTORY_LIMIT = 5;
}

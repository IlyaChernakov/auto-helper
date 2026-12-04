package com.example.autoHelperBot.exception;

/**
 * Ошибка работы с локальной базой SQLite.
 *
 * <p>В исходном коде все методы {@code SQLiteHelper} выглядели так:
 * <pre>{@code
 * try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
 *     ...
 * } catch (SQLException ignored) {
 * }
 * }</pre>
 * То есть любая проблема с БД (нет таблицы, заблокирован файл, кончилось
 * место) <b>молча проглатывалась</b>: бот отвечал «успешно», а данные
 * терялись без следа.
 *
 * <p>Теперь ошибка оборачивается в это unchecked-исключение, логируется
 * и доходит до обработчика, который сообщает пользователю о проблеме.
 */
public class DatabaseException extends RuntimeException {

    public DatabaseException(String message, Throwable cause) {
        super(message, cause);
    }

    public DatabaseException(String message) {
        super(message);
    }
}

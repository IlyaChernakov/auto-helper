package com.example.autoHelperBot.specs;

import com.example.autoHelperBot.config.AppProperties;
import com.example.autoHelperBot.exception.DatabaseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

/**
 * Доступ к локальной базе данных SQLite.
 *
 * <p><b>Что было не так в исходной версии и что изменено:</b>
 * <ol>
 *   <li><b>Одно общее соединение.</b> Класс хранил один
 *       {@code java.sql.Connection} в поле. К нему одновременно обращались
 *       поток Telegram-бота (long polling) и поток планировщика — JDBC-соединение
 *       не потокобезопасно, а SQLite к тому же не любит параллельные писатели.
 *       Теперь на каждую операцию открывается своё короткое соединение
 *       (try-with-resources), а конкурентность сглажена режимом WAL и
 *       {@code busy_timeout}.</li>
 *   <li><b>Проглоченные ошибки.</b> Все {@code insert}-методы заканчивались
 *       {@code catch (SQLException ignored) {}} — данные терялись молча.
 *       Теперь ошибка логируется и оборачивается в {@link DatabaseException}.</li>
 *   <li><b>Путь к БД.</b> Был зашит как {@code "src/main/db_auto_helper.db"}
 *       (относительно рабочего каталога) и не работал при запуске из jar.
 *       Теперь путь берётся из {@code app.db-path}, каталог создаётся
 *       автоматически.</li>
 *   <li><b>Схема БД.</b> Таблицы нигде не создавались — они существовали лишь
 *       в закоммиченном файле БД. Теперь {@link #initSchema()} создаёт их
 *       при старте, поэтому файл БД больше не нужно хранить в git.</li>
 *   <li><b>Сырой SQL снаружи.</b> Метод {@code selectMileage(String sql)}
 *       принимал готовую SQL-строку от вызывающего кода и падал, если строк
 *       не было ({@code rs.getString()} без {@code rs.next()}). Заменён на
 *       типизированные методы, возвращающие {@link OptionalInt}.</li>
 * </ol>
 *
 * <p>Класс зарегистрирован как Spring-бин: Spring сам создаст единственный
 * экземпляр и внедрит его туда, где он нужен (раньше вызывающий код делал
 * {@code new SQLiteHelper()} в статических полях).
 */
@Component
public class SQLiteHelper {

    private static final Logger log = LoggerFactory.getLogger(SQLiteHelper.class);

    /**
     * Сколько миллисекунд SQLite ждёт освобождения блокировки, прежде чем
     * вернуть {@code SQLITE_BUSY}. Без этого при одновременной записи из
     * двух потоков операция падала бы сразу.
     */
    private static final String PRAGMA_BUSY_TIMEOUT = "PRAGMA busy_timeout=5000";

    /** WAL позволяет читать во время записи (лучше для «бот + планировщик»). */
    private static final String PRAGMA_JOURNAL_MODE = "PRAGMA journal_mode=WAL";

    private final String jdbcUrl;

    /**
     * @param appProperties конфигурация приложения; используется {@code app.db-path}
     */
    public SQLiteHelper(AppProperties appProperties) {
        this.jdbcUrl = buildJdbcUrl(appProperties.dbPath());
        initSchema();
    }

    /**
     * Превращает путь из конфигурации в абсолютный JDBC-URL и готовит каталог.
     *
     * @param dbPath путь из {@code app.db-path} (может быть относительным)
     * @return JDBC-URL вида {@code jdbc:sqlite:/абсолютный/путь}
     */
    private static String buildJdbcUrl(String dbPath) {
        Path dbFile = Path.of(dbPath).toAbsolutePath().normalize();
        Path parent = dbFile.getParent();
        if (parent != null) {
            try {
                Files.createDirectories(parent);
            } catch (IOException e) {
                throw new DatabaseException("Не удалось создать каталог для БД: " + parent, e);
            }
        }
        return "jdbc:sqlite:" + dbFile;
    }

    /**
     * Создаёт отсутствующие таблицы.
     *
     * <p>Идемпотентно: {@code CREATE TABLE IF NOT EXISTS} ничего не делает,
     * если таблица уже есть, поэтому метод безопасен для существующих БД.
     */
    private void initSchema() {
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            for (String ddl : Constants.SCHEMA_DDL) {
                statement.execute(ddl);
            }
            log.info("Схема БД готова: {}", jdbcUrl);
        } catch (SQLException e) {
            throw new DatabaseException("Не удалось инициализировать схему БД: " + jdbcUrl, e);
        }
    }

    /**
     * Открывает новое соединение с нужными PRAGMA.
     *
     * <p>Вызывающий код обязан закрыть соединение (try-with-resources).
     *
     * @return готовое к работе соединение
     * @throws SQLException если драйвер не смог открыть файл БД
     */
    private Connection openConnection() throws SQLException {
        Connection connection = DriverManager.getConnection(jdbcUrl);
        try (Statement statement = connection.createStatement()) {
            statement.execute(PRAGMA_JOURNAL_MODE);
            statement.execute(PRAGMA_BUSY_TIMEOUT);
        }
        return connection;
    }

    // -----------------------------------------------------------------------
    //  Запись
    // -----------------------------------------------------------------------

    /**
     * Логирует обращение пользователя к боту.
     *
     * @param userName    имя пользователя или название группы
     * @param command     текст команды (или самого сообщения)
     * @param requestTime время обращения в формате {@code dd-MM-yyyy HH:mm:ss}
     */
    public void logRequest(String userName, String command, String requestTime) {
        executeUpdate(
                "INSERT INTO requests (user_name, command_bot, request_time) VALUES (?, ?, ?)",
                userName, command, requestTime);
    }

    /**
     * Сохраняет новый порог замены масла в двигателе.
     *
     * @param oilChangeMileage пробег на момент фиксации интервала
     * @param thresholdMileage пробег, при котором пора менять масло
     * @param createTime       время записи
     */
    public void insertEngine(String oilChangeMileage, String thresholdMileage, String createTime) {
        executeUpdate(
                "INSERT INTO engine (oil_change_mileage, mileage_replacement, create_time) VALUES (?, ?, ?)",
                oilChangeMileage, thresholdMileage, createTime);
    }

    /**
     * Сохраняет новый порог замены масла в АКПП.
     *
     * @param oilChangeMileage пробег на момент фиксации интервала
     * @param thresholdMileage пробег, при котором пора менять масло
     * @param createTime       время записи
     */
    public void insertTransmission(String oilChangeMileage, String thresholdMileage, String createTime) {
        executeUpdate(
                "INSERT INTO transmission (oil_change_mileage, mileage_replacement, create_time) VALUES (?, ?, ?)",
                oilChangeMileage, thresholdMileage, createTime);
    }

    /**
     * Сохраняет обнаруженную ошибку OBD.
     *
     * @param code        код ошибки, например {@code P0300}
     * @param description описание ошибки (на русском, как отдаёт Starline)
     * @param timestamp   время возникновения ошибки (по данным автомобиля)
     * @param createTime  время получения ошибки ботом
     */
    public void insertError(String code, String description, String timestamp, String createTime) {
        executeUpdate(
                "INSERT INTO errors (code, description, timestamp, create_time) VALUES (?, ?, ?, ?)",
                code, description, timestamp, createTime);
    }

    /**
     * Добавляет администратора.
     *
     * <p>Зарезервировано под будущее управление доступом; сейчас не вызывается —
     * ограничение доступа реализовано через {@code telegram.allowed-chat-ids}.
     *
     * @param name       имя администратора
     * @param createTime время записи
     */
    public void insertAdmin(String name, String createTime) {
        executeUpdate("INSERT INTO admins (name, create_time) VALUES (?, ?)", name, createTime);
    }

    /**
     * Общий помощник для INSERT/UPDATE.
     *
     * @param sql    SQL с {@code ?}-параметрами
     * @param params значения параметров в порядке следования
     * @throws DatabaseException если запись не удалась
     */
    private void executeUpdate(String sql, String... params) {
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                statement.setString(i + 1, params[i]);
            }
            statement.executeUpdate();
        } catch (SQLException e) {
            // Раньше здесь было catch (SQLException ignored) {} — ошибка исчезала.
            log.error("Ошибка записи в БД. SQL: {}", sql, e);
            throw new DatabaseException("Ошибка записи в БД", e);
        }
    }

    // -----------------------------------------------------------------------
    //  Чтение
    // -----------------------------------------------------------------------

    /**
     * Возвращает последние N обращений к боту.
     *
     * <p><b>Исправлена ошибка.</b> Прежний запрос
     * {@code ORDER BY id DESC LIMIT 5 OFFSET 1} отбрасывал самую свежую запись,
     * хотя команда {@code /requests} обещает «5 последних». Теперь выбираются
     * действительно последние записи (в обратном порядке — вызывающий код
     * может развернуть их для показа).
     *
     * @param limit максимальное число записей (минимум 1)
     * @return список записей от новых к старым
     */
    public List<RequestRecord> selectLastRequests(int limit) {
        String sql = "SELECT id, user_name, command_bot, request_time FROM requests "
                + "ORDER BY id DESC LIMIT ?";
        List<RequestRecord> requests = new ArrayList<>();
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, Math.max(1, limit));
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    requests.add(new RequestRecord(
                            rs.getInt("id"),
                            rs.getString("user_name"),
                            rs.getString("command_bot"),
                            rs.getString("request_time")));
                }
            }
        } catch (SQLException e) {
            log.error("Не удалось прочитать историю запросов", e);
            throw new DatabaseException("Не удалось прочитать историю запросов", e);
        }
        return requests;
    }

    /**
     * @return последний сохранённый порог замены масла в двигателе,
     *         либо пусто, если порог ещё не задавали
     */
    public OptionalInt selectLatestEngineThreshold() {
        return selectLatestThreshold(
                "SELECT mileage_replacement FROM engine ORDER BY id DESC LIMIT 1",
                "engine");
    }

    /**
     * @return последний сохранённый порог замены масла в АКПП,
     *         либо пусто, если порог ещё не задавали
     */
    public OptionalInt selectLatestTransmissionThreshold() {
        return selectLatestThreshold(
                "SELECT mileage_replacement FROM transmission ORDER BY id DESC LIMIT 1",
                "transmission");
    }

    /**
     * Читает одну целочисленную величину из БД.
     *
     * <p>Запрос приходит из константы внутри класса (не из пользовательского
     * ввода), поэтому подстановка имени таблицы в {@code log} безопасна.
     *
     * @param sql   SQL, возвращающий одну строку с одним числовым полем
     * @param table имя таблицы — только для сообщений в логе
     * @return значение либо {@link OptionalInt#empty()}, если данных нет
     */
    private OptionalInt selectLatestThreshold(String sql, String table) {
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            // Проверка rs.next() обязательна: без неё getString() бросал
            // SQLException «ResultSet closed / no current row».
            if (!rs.next()) {
                log.debug("В таблице {} пока нет записей — порог не задан", table);
                return OptionalInt.empty();
            }
            String rawValue = rs.getString(1);
            if (rawValue == null || rawValue.isBlank()) {
                return OptionalInt.empty();
            }
            return OptionalInt.of(Integer.parseInt(rawValue.trim()));
        } catch (NumberFormatException e) {
            // В БД могло остаться нечисловое значение — не роняем планировщик.
            log.warn("Некорректное значение порога в таблице {} — игнорируем", table, e);
            return OptionalInt.empty();
        } catch (SQLException e) {
            log.error("Не удалось прочитать порог из таблицы {}", table, e);
            throw new DatabaseException("Не удалось прочитать порог из таблицы " + table, e);
        }
    }

    /**
     * Запись истории обращений (представление строки таблицы {@code requests}).
     *
     * @param id          идентификатор записи
     * @param userName    имя пользователя или название группы
     * @param command     команда или текст сообщения
     * @param requestTime время обращения
     */
    public record RequestRecord(int id, String userName, String command, String requestTime) {
    }
}

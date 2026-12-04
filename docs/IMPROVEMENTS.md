# auto-helper: предложения по улучшению

Документ описывает проблемы исходной версии проекта **auto-helper** (Spring Boot 3.4.2, Java 17,
Telegram-бот + телематика Starline + SQLite) и конкретные способы их исправления.
Для каждого пункта: где именно проблема (`файл:строка`), почему это плохо, что делать
(с фрагментами «было → стало») и текущий статус.

**Аудируемая версия:** `C:\Users\Admin\IdeaProjects\auto-helper` — 8 Java-файлов, `pom.xml`,
`application.properties`, закоммиченная `src/main/db_auto_helper.db`.
**Состояние рефакторинга:** `staging/auto-helper` — рефакторинг выполняется параллельно,
статусы сняты на **2026-12-04 11:29 (+07:00)** и могут отставать от фактического состояния.
На момент снимка в staging закрыто 19 пунктов из 30, ещё 4 закрыты частично; открытыми
остаются преимущественно организационные меры безопасности (раздел 5) и часть P2.
**Репозиторий:** <https://github.com/BOCTOK22rus/auto-helper> (публичный; ветки `main`, `add_api`).

> В документе **нет реальных значений секретов**: токены, пароли, e-mail, chat id и IP
> замаскированы плейсхолдерами. Названия переменных, файлов и строк кода — настоящие.

## Легенда статусов

| Статус | Значение |
| --- | --- |
| ✅ | Исправлено в текущем рефакторинге (в staging есть соответствующее изменение) |
| 🟡 | Исправлено частично: механизм уже заложен в staging, но исходная проблема ещё воспроизводима |
| ⏳ | Рекомендуется: в исходной версии присутствует, в staging исправления пока нет |

---

## 1. Резюме

### 1.1. Итог аудита

- Всего пунктов: **30** — P0: **8**, P1: **10**, P2: **12**.
- Главный риск — не архитектура, а **безопасность**: рабочий токен Telegram-бота, секрет
  приложения Starline, пароль/хеш пароля пользователя и идентификатор устройства лежали
  в публичном git-репозитории, а вместе с ними — **база с реальными логами пользователей**.
  Скомпрометированные значения считаются уже утёкшими: их нужно **перевыпустить**, а не просто
  удалить из кода (подробности — в разделе 5). В staging исходники уже очищены от секретов,
  но значения не перевыпущены, а история git не очищена — поэтому пункт остаётся 🟡.
- Далее по важности: хрупкий слой SQLite (одно общее соединение, проглоченные ошибки,
  схема только в закоммиченном `.db`), планировщик, запущенный вне Spring и теряющийся
  от первой же ошибки, и клиент Starline, который на каждую команду заново проходит
  всю цепочку авторизации.
- Значительная часть перечисленного уже закрыта в staging: конфигурация вынесена в
  `@ConfigurationProperties` (секретов в исходниках больше нет), добавлены `.gitignore`,
  `.env.example`, DDL-схема в `Constants`, общий `DateTimes` и `HttpClient` с таймаутами.

### 1.2. Сводная таблица приоритетов

| № | Приоритет | Пункт | Ожидаемый эффект | Статус |
| --- | --- | --- | --- | --- |
| P0-1 | P0 | Секреты в git: токен бота, `APP_SECRET`, `USER_PASS`, e-mail/ID, `DEVICE_ID` | Устраняет захват бота и аккаунта Starline | 🟡 |
| P0-2 | P0 | Токен бота прямо в URL в `Scheduler.java:52` и внутри собранного `jar` | Убирает дублирующую утечку и попадание токена в логи | ✅ |
| P0-3 | P0 | В git закоммичена `db_auto_helper.db` с логами пользователей; нет `.gitignore` | Устраняет утечку персональных данных | 🟡 |
| P0-4 | P0 | Жёстко зашитые `chat_id`, `user_ip`, секреты в константах — нет внешней конфигурации | Позволяет менять окружение без пересборки, убирает PII из кода | ✅ |
| P0-5 | P0 | `SQLiteHelper`: одно общее `Connection`, `catch (SQLException ignored)`, соединение не закрывается | Устраняет порчу/потерю данных и «тихие» сбои БД | ✅ |
| P0-6 | P0 | Схема БД только в закоммиченном файле, путь `src/main/db_auto_helper.db` | Приложение запускается на чистой машине, а не только в IDE | ✅ |
| P0-7 | P0 | `selectMileage()` без `rs.next()`, `LIMIT 5 OFFSET 1` теряет свежий запрос | Устраняет падение планировщика и неверный вывод `/requests` | ✅ |
| P0-8 | P0 | Планировщик вне Spring: гонка старта, спам уведомлений, тихая остановка после ошибки | Предсказуемый запуск и работа напоминаний | ✅ |
| P1-9 | P1 | `ApiStarline`: 4 HTTP-запроса авторизации на каждую команду, нет кэша и обработки 401 | Ускоряет команды в разы, снижает риск блокировки Starline | ✅ |
| P1-10 | P1 | HTTP-код продублирован в 5 методах, нет таймаутов, `Scanner` не закрывается, секреты в query string | Надёжность и безопасность интеграции | ✅ |
| P1-11 | P1 | `@SneakyThrows`, `RuntimeException` без контекста, нет логирования и тестов | Диагностируемость сбоев | ✅ |
| P1-12 | P1 | `TelegramBot`: импортирован чужой `ParseException`, `TelegramApiException` глушится, ветки дублируются | Пользователь получает ответ, ошибки видны | ✅ |
| P1-13 | P1 | Нет авторизации: любой пользователь меняет пороги; `admins`/`insertAdmins` не используются | Защита от порчи данных и ложных уведомлений | ✅ |
| P1-14 | P1 | Команды в группе (`/engine@Бот 8000`) не распознаются | Корректная работа в групповом чате | ✅ |
| P1-15 | P1 | Нет валидации аргумента: `/engine -5000` включает мгновенные уведомления | Устраняет ложные срабатывания | 🟡 |
| P1-16 | P1 | Формат даты/пояса продублирован; `LocalDateTime.now()` в поясе сервера | Единое время в ответах и БД | ✅ |
| P1-17 | P1 | `commons-codec` не объявлен в pom; лишние зависимости; Lombok 1.18.26 на JDK 21+ | Сборка на JDK 21+, меньше зависимостей | ✅ |
| P1-18 | P1 | SQLite без WAL/`busy_timeout` при двух потоках записи | Нет `SQLITE_BUSY` и потери записей | ✅ |
| P2-19 | P2 | Нет graceful shutdown: executor и соединения не закрываются | Корректная остановка процесса | ✅ |
| P2-20 | P2 | Пробеги и id хранятся в `TEXT`, `Integer.parseInt` при каждом чтении | Типобезопасность и меньше падений разбора | ⏳ |
| P2-21 | P2 | `artifactId helper1`, пустые `licenses`/`developers`/`scm`, нет лицензии | Публичная публикация проекта | 🟡 |
| P2-22 | P2 | Устаревшие `telegrambots 6.5.0`, `org.json 20220924`, `gson 2.8.9` | Безопасность и поддержка зависимостей | ⏳ |
| P2-23 | P2 | Мёртвый код: `@AllArgsConstructor` у `ApiStarline`, `@PropertySource`, лишний `@ComponentScan` | Читаемость и предсказуемость Spring | ✅ |
| P2-24 | P2 | Длинные списки ошибок OBD (> 4096 символов) не обрезаются | Ответ доходит вместо ошибки Telegram | ✅ |
| P2-25 | P2 | README 13 байт, нет документации по конфигурации и секретам | Порог входа и сопровождение | ✅ |
| P2-26 | P2 | Нет health/metrics (`actuator`) и структурированных логов | Наблюдаемость в эксплуатации | ⏳ |
| P2-27 | P2 | Нет резервного копирования БД и миграции данных из старой `db_auto_helper.db` | Сохранность истории | ⏳ |
| P2-28 | P2 | PII в таблице `requests` хранится бессрочно, нет политики хранения | Соблюдение приватности | ⏳ |
| P2-29 | P2 | Ошибки OBD вставляются повторно при каждом `/errors`, таблица растёт | Контроль объёма БД | ⏳ |
| P2-30 | P2 | Нет ограничения частоты команд на пользователя | Защита Starline API и бота от спама | ⏳ |

---

## 2. P0 — критично

### P0-1. Секреты в git: токен бота, секрет Starline, пароль, e-mail, ID, устройство

**Где:**

- `src/main/resources/application.properties:2` — `bot.token` открытым текстом;
- `src/main/java/com/example/autoHelperBot/specs/Constants.java:5-10` — `USER_EMAIL` (5),
  `USER_ID` (6), `DEVICE_ID` (7), `APP_ID` (8), `APP_SECRET` (9), `USER_PASS` (10);
- `src/main/java/com/example/autoHelperBot/service/Scheduler.java:52` — токен бота в URL
  (см. отдельный пункт P0-2).

**Проблема.** Все перечисленные значения закоммичены в публичный репозиторий
`github.com/BOCTOK22rus/auto-helper` и лежат там в истории всех веток. `USER_PASS` — это
хеш пароля Starline, который API принимает в поле `pass`; `APP_SECRET` — секрет приложения,
дающий доступ к API от имени приложения. Токен бота позволяет полностью управлять ботом
(читать/отправлять сообщения, менять меню, удалять webhook).

**Почему это плохо.** Любой, кто клонировал репозиторий (включая форки и зеркала), получает
рабочие учётные данные. Удаление строки из `HEAD` ничего не исправляет: значение остаётся
в истории, в форках, в кэше GitHub и в скачанных `jar`. Компрометацию нужно считать
состоявшейся **с момента первого публичного коммита**.

**Как исправить (код).** Секреты — только из окружения; в исходниках — имена переменных.

Было (`Constants.java:5-10`):

```java
public static final String USER_EMAIL = "<EMAIL>";
public static final String USER_PASS  = "<ХЕШ_ПАРОЛЯ>";
public static final String APP_SECRET = "<СТАРЛИН-СЕКРЕТ>";
public static final String DEVICE_ID  = "<DEVICE_ID>";
```

Стало (staging, `config/StarlineProperties.java:26-35`):

```java
@ConfigurationProperties(prefix = "starline")
public record StarlineProperties(
        String appId, String appSecret, String userEmail, String userPass,
        String userId, String deviceId, String userIp, String zoneId) { ... }
```

Было (`application.properties:2`):

```properties
bot.token=<РЕАЛЬНЫЙ_ТОКЕН>
```

Стало (staging, `src/main/resources/application.properties:28`):

```properties
bot.token=${BOT_TOKEN:}
```

Проверку полноты конфигурации лучше делать на старте, а не получать `null` в середине
обработки команды — в staging для этого есть `StarlineProperties.missingRequired()`
(`config/StarlineProperties.java:64-72`).

**Дополнительно.** Перевыпуск значений и очистка истории — обязательные шаги, они вынесены
в раздел 5 «Безопасность: что сделать немедленно». `.gitignore` (в staging уже добавлен)
защищает только будущие коммиты.

**Статус.** 🟡 В staging секретов в `Constants` и `application.properties` больше нет,
но: (а) значения не перевыпущены, (б) история git не очищена, (в) старые значения
по-прежнему доступны в истории и форках. Пункт нельзя закрывать только правкой файлов.

---

### P0-2. Токен бота в URL и внутри собранного jar

**Где:** `src/main/java/com/example/autoHelperBot/service/Scheduler.java:52`.

**Проблема.** Уведомление отправляется вручную, минуя `TelegramBot`, с токеном,
вшитым в строку URL:

```java
// Scheduler.java:49-52 (было)
URL url = new URL("https://api.telegram.org/bot<ТОКЕН>/sendMessage");
```

Тот же токен попадает в артефакты: `target/classes/application.properties` и
`target/helper1-0.0.1-SNAPSHOT.jar` (в staging-копии такой jar лежит, 70 МБ) — то есть
секрет дублируется в бинарном виде. `target/` не отслеживается git (проверено по индексу),
но отсутствие `.gitignore` в оригинале означает, что один неаккуратный `git add .` —
и jar с токеном уходит в публичный репозиторий.

**Почему это плохо.** URL с токеном может попасть в логи, в HAR-файлы, в скриншоты,
в issue с трейсом; ручная отправка дублирует логику `TelegramBot` и не переиспользует
клиент telegrambots. Плюс в `sendNotification` нет таймаутов (`Scheduler.java:53`), а
`@SneakyThrows` (строка 49) маскирует сетевые исключения.

**Как исправить.** Отправлять уведомления через `TelegramBot`/`TelegramClient` с токеном
из конфигурации (`BotProperties`), а не собирать URL вручную:

```java
// стало (staging, Scheduler.java:85-88,148-153 — сокращённо)
@Scheduled(initialDelayString = "${app.mileage-check.initial-delay-ms:600000}",
           fixedDelayString   = "${app.mileage-check.period-ms:3600000}")
public void checkMileageThresholds() {
    ...
    telegramBot.sendMessage(chatId, message);   // токен живёт только в TelegramBot/BotProperties
}
```

**Статус.** ✅ В staging `Scheduler` переписан: отправка идёт через
`TelegramBot.sendMessage(...)` (`Scheduler.java:153`), URL с токеном и `@SneakyThrows`
удалены, токен берётся из `BotProperties` (`TelegramBot.java:76`). Осталось: собранные
ранее артефакты `target/` (включая jar ~70 МБ) содержат старый токен — их нужно удалить
и пересобрать после ротации, см. раздел 5, шаг 5.

---

### P0-3. В git закоммичена база с персональными данными; нет .gitignore

**Где:** `src/main/db_auto_helper.db` (32 КБ, отслеживается git), `Constants.java:11`
(`DB_PATH = "src/main/db_auto_helper.db"`). В оригинале `.gitignore` отсутствует (проверено:
в индексе git нет ни `.gitignore`, ни `docs/`).

**Проблема.** Файл содержит не пустую схему, а **реальные рабочие данные**: таблицы
`requests`, `engine`, `transmission`, `errors`, `admins` и записи с именем пользователя,
командами и датами запросов (содержимое проверено чтением файла; конкретные значения
в документ не переносятся). Схема БД существует **только** в этом файле: ни в коде, ни
в миграциях DDL нет (см. P0-6).

**Почему это плохо.** Публичный репозиторий = публичные персональные данные пользователя
(Telegram username, история запросов, даты активности, возможно e-mail/устройство).
Это утечка PII, а не «мусорный файл»: она требует удаления из истории, а не только
`git rm`. Кроме того, отсутствие `.gitignore` означает, что `target/`, `.idea/`,
`application-local.properties` и локальные `.db` не защищены от коммита.

**Как исправить.**

1. `git rm --cached src/main/db_auto_helper.db` (файл оставить локально как источник данных
   для миграции, но он не должен отслеживаться).
2. Добавить `.gitignore` (в staging уже есть `staging/auto-helper/.gitignore`): `*.db`,
   `*.db-wal`, `*.db-shm`, `data/`, `target/`, `.idea/`, `application-local.properties`, `.env`.
3. Очистить историю (`git filter-repo --path src/main/db_auto_helper.db --invert-paths`),
   см. раздел 5.
4. Не вставлять новые данные в git: перенести рабочую БД в `data/` (staging:
   `app.db-path=${APP_DB_PATH:data/auto_helper.db}`) и наполнять её через код.

**Статус.** 🟡 `.gitignore` добавлен, файл `src/main/db_auto_helper.db` из staging удалён
(проверено 11:29). Не закрыто: очистка истории git, перевыпуск секретов и проверка
форков/кэшей — это организационные шаги раздела 5, их нельзя выполнить правкой
рабочего дерева.

---

### P0-4. Жёстко зашитые chat_id, user_ip и секреты — нет внешней конфигурации

**Где:**

- `Scheduler.java:37` и `:40` — `sendNotification("<CHAT_ID>", ...)`, id группы зашит в код;
- `ApiStarline.java:150` — `connection.setRequestProperty("user_ip", "<IP>")`;
- `Constants.java:5-10` — остальные значения (P0-1).

**Проблема.** Смена чата для уведомлений, IP сервера или аккаунта Starline требует правки
исходников и пересборки. `user_ip` — адрес из диапазона `100.64.0.0/10` (CGNAT/Tailscale),
то есть инфраструктурная привязка, которая почти наверняка устареет при переезде.
Значения из `Constants` — `public static final`, поэтому физически вшиты в байткод
всех собранных `jar`.

**Почему это плохо.** Пересборка ради смены чата — это деплой с риском; кроме того,
идентификаторы пользователя (chat id, device id) — это PII/инфраструктурные данные,
которым не место в публичном коде. Ошибка в `user_ip` приводит к непонятному отказу
авторизации Starline без диагностики.

**Как исправить.** Вынести всё в `@ConfigurationProperties` + переменные окружения
и сделать `user_ip` необязательным (если пусто — заголовок не отправлять):

```java
// стало (staging, config/TelegramProperties.java:20-26 + application.properties:57-58)
@ConfigurationProperties(prefix = "telegram")
public record TelegramProperties(String notifyChatId, String allowedChatIds) { ... }
```

```properties
telegram.notify-chat-id=${TELEGRAM_NOTIFY_CHAT_ID:}
telegram.allowed-chat-ids=${TELEGRAM_ALLOWED_CHAT_IDS:}
starline.user-ip=${STARLINE_USER_IP:}
```

**Статус.** ✅ В staging `Scheduler` берёт chat id из `TelegramProperties`
(`Scheduler.java:161-173`), `ApiStarline` — `user_ip` из `StarlineProperties` и отправляет
заголовок только если он задан (`ApiStarline.java:271-275`), `DEVICE_ID` и секреты —
из конфигурации. Жёстких `chat_id`/`user_ip` в коде не осталось.

---

### P0-5. SQLiteHelper: одно общее соединение, проглоченные SQLException, соединение не закрывается

**Где:** `src/main/java/com/example/autoHelperBot/specs/SQLiteHelper.java`

- `:9` — единственное поле `private Connection connection;`
- `:11-16` — конструктор: `catch (SQLException ignored) {}` (строка 14) — если БД не
  открылась, объект создаётся «полуживым»;
- `:26`, `:38`, `:50`, `:63`, `:74` — `catch (SQLException ignored) {}` во **всех** insert-методах;
- соединение нигде не закрывается; `AutoCloseable` не реализован.

**Проблема.** Один и тот же `java.sql.Connection` используется одновременно потоком
Telegram long polling (запись в `requests`/`errors`/`engine`) и потоком планировщика
(`selectMileage` каждые 1 час). `Connection` не потокобезопасен; при параллельных
операциях возможны `SQLITE_BUSY`, «рваные» чтения и `IllegalStateException`. Любая ошибка
БД (нет таблицы, файл занят, диск полон) молча проглатывается: бот отвечает «успешно»,
а данные потеряны без следа.

**Почему это плохо.** Это класс «тихих» потерь: пользователь ставит порог замены масла,
получает подтверждение, а запись не сохранилась. Диагностировать невозможно — логов нет
(P1-11). При этом `@Component` (строка 7) создаёт ещё один экземпляр в контексте Spring,
а `new SQLiteHelper()` в статических полях `Scheduler.java:19` и `ApiStarline.java:29`
создаёт ещё два соединения — всего три одновременных подключения к одному файлу.

**Как исправить.** Соединение на операцию (или пул), явные транзакции, проброс исключений
в собственный `DatabaseException`, закрытие в `try-with-resources`, один Spring-бин:

```java
// было: одно поле на весь класс + молчание
private Connection connection;
public SQLiteHelper() {
    try { connection = DriverManager.getConnection("jdbc:sqlite:" + DB_PATH); }
    catch (SQLException ignored) {}
}

// стало: соединение на операцию, ошибка не теряется (staging: SQLiteHelper.java)
private Connection open() throws SQLException {
    Connection c = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
    try (Statement st = c.createStatement()) {
        st.execute("PRAGMA journal_mode=WAL");
        st.execute("PRAGMA busy_timeout=5000");
    }
    return c;
}

public void insertRequests(String user, String command, String time) {
    String sql = "INSERT INTO requests(user_name, command_bot, request_time) VALUES(?,?,?)";
    try (Connection c = open(); PreparedStatement ps = c.prepareStatement(sql)) {
        ps.setString(1, user); ps.setString(2, command); ps.setString(3, time);
        ps.executeUpdate();
    } catch (SQLException e) {
        throw new DatabaseException("Не удалось записать запрос в БД", e);
    }
}
```

**Статус.** ✅ В staging `SQLiteHelper` переписан: соединение на операцию в
`try-with-resources` (`openConnection()`, `SQLiteHelper.java:124-131`), все ошибки
логируются и оборачиваются в `DatabaseException` (`:210-222`), статические
`new SQLiteHelper()` удалены, класс — Spring-бин (`:54`).

---

### P0-6. Схема БД только в закоммиченном файле; путь к БД относительно CWD

**Где:** `Constants.java:11` — `DB_PATH = "src/main/db_auto_helper.db"`;
`SQLiteHelper.java:13` — `DriverManager.getConnection("jdbc:sqlite:" + DB_PATH)`.
DDL-скриптов в коде нет ни в одном файле.

**Проблема.** Путь `src/main/db_auto_helper.db` — относительный, то есть зависит от
текущего рабочего каталога процесса. Он работает в IDE (CWD = корень проекта), но не
работает при запуске `java -jar target/...` с другим CWD и на сервере, где каталога
`src/main` нет. Таблицы нигде не создаются: на чистой машине SQLite создаёт пустой файл,
и все `INSERT`/`SELECT` падают — но падают **молча** из-за P0-5. То есть приложение
「работает」 только благодаря случайно закоммиченной базе.

**Почему это плохо.** Проект нельзя развернуть на чистом окружении; нельзя запустить тесты;
нельзя восстановить после потери файла. Схема живёт вне системы контроля версий (в бинарном
файле), её нельзя review-ить и мигрировать.

**Как исправить.** DDL в коде + идемпотентная инициализация при старте + путь из конфигурации:

```java
// стало (staging, specs/Constants.java:36-77)
public static final List<String> SCHEMA_DDL = List.of(
    "CREATE TABLE IF NOT EXISTS requests (id INTEGER PRIMARY KEY AUTOINCREMENT, ...)",
    "CREATE TABLE IF NOT EXISTS engine (...)",
    "CREATE TABLE IF NOT EXISTS transmission (...)",
    "CREATE TABLE IF NOT EXISTS errors (...)",
    "CREATE TABLE IF NOT EXISTS admins (...)"
);
```

```properties
# стало (staging, application.properties:68)
app.db-path=${APP_DB_PATH:data/auto_helper.db}
```

`SQLiteHelper` при старте создаёт каталог (`Files.createDirectories`) и выполняет
`SCHEMA_DDL` в `initSchema()` (`SQLiteHelper.java:104-114`).

**Статус.** ✅ В staging `SQLiteHelper` создаёт каталог и применяет `Constants.SCHEMA_DDL`
при старте, путь берётся из `app.db-path` (`SQLiteHelper.java:74-96`).

---

### P0-7. selectMileage без rs.next() падает; selectAllRequests теряет свежий запрос

**Где:** `SQLiteHelper.java:100-108` и `:78-98`; вызовы — `Scheduler.java:30-34`,
`TelegramBot.java:120-123`.

**Проблема 1.** `selectMileage(String sql)` выполняет запрос и сразу вызывает
`rs.getString("mileage_replacement")` (строка 104), **не вызывая `rs.next()`**. На SQLite
это даёт `SQLException: ResultSet closed`/`no current row`, который оборачивается в
`RuntimeException` (строки 105-107):

```java
// было (SQLiteHelper.java:100-108)
public String selectMileage(String sql) {
    try (Statement stmt = connection.createStatement();
         ResultSet rs = stmt.executeQuery(sql)) {
        return rs.getString("mileage_replacement");   // rs.next() отсутствует
    } catch (SQLException e) {
        throw new RuntimeException(e);
    }
}
```

**Проблема 2.** Тот же метод принимает готовую SQL-строку от вызывающего кода
(`Scheduler.java:31-34` передаёт `"SELECT * FROM engine ORDER BY id DESC LIMIT 1"`) —
это открывает путь к SQL-инъекции, если когда-нибудь в строку попадёт пользовательский
ввод, и не даёт типизированного результата.

**Проблема 3.** `Scheduler.java:30` — `Integer.parseInt(getMileage())`, а
`SQLiteHelper.selectMileage` вызывается на пустой таблице (первый запуск, БД создана
только что) — результат `null` → `NumberFormatException`/`NPE`. Исключение уходит из
задачи `ScheduledExecutorService` и **навсегда отключает** периодическую проверку
(см. P0-8).

**Проблема 4.** `selectAllRequests()` (`SQLiteHelper.java:79`) сортирует
`ORDER BY id DESC LIMIT 5 OFFSET 1`: `OFFSET 1` отбрасывает **самую свежую** запись,
хотя команда `/requests` обещает «5 последних». При пустой таблице метод возвращает
пустую строку, `TelegramBot.sendMessage` отправляет пустой текст, Telegram отвечает
`400 Bad Request` — исключение проглатывается (`TelegramBot.java:191`), пользователь
не получает **ничего**.

**Как исправить.** Типизированный метод с обязательным `next()` и корректным SQL:

```java
// стало (предложение)
public OptionalInt selectLastMileageThreshold(Table table) {
    String sql = "SELECT mileage_replacement FROM " + table + " ORDER BY id DESC LIMIT 1";
    try (Connection c = open(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
        return rs.next() ? OptionalInt.of(Integer.parseInt(rs.getString(1).trim())) : OptionalInt.empty();
    } catch (SQLException e) {
        throw new DatabaseException("Не удалось прочитать порог замены из " + table, e);
    }
}
```

и `selectAllRequests()` — без `OFFSET`:

```sql
-- было: LIMIT 5 OFFSET 1 → теряется самый свежий запрос
SELECT * FROM (SELECT * FROM requests ORDER BY id DESC LIMIT 5 OFFSET 1) ORDER BY id ASC;
-- стало: ровно 5 последних
SELECT * FROM (SELECT * FROM requests ORDER BY id DESC LIMIT 5) ORDER BY id ASC;
```

**Статус.** ✅ В staging `selectMileage(String sql)` заменён на типизированные
`selectLatestEngineThreshold()`/`selectLatestTransmissionThreshold()` с обязательным
`rs.next()` и `OptionalInt` (`SQLiteHelper.java:267-316`), `OFFSET 1` убран в
`selectLastRequests()` (`:240-261`), пустая история обрабатывается отдельно
(`TelegramBot.java:298-302`).

---

### P0-8. Планировщик вне Spring: гонка старта, вечный спам и тихая остановка

**Где:** `AutoHelperBot.java:14-17`, `Scheduler.java:17-27`, `:29-42`.

```java
// было (AutoHelperBot.java:14-17)
Scheduler scheduler = new Scheduler() {};       // анонимный подкласс abstract-класса
SpringApplication.run(AutoHelperBot.class, args);
scheduler.scheduleApiCallAtFixedRate(0, 1, TimeUnit.HOURS);
```

**Проблема 1. Запуск вне Spring.** `Scheduler` — `abstract`-класс без `@Component`
(`Scheduler.java:17`), инстанцируется анонимным подклассом. Его статическое поле
`dbHelper` (`:19`) создаёт **третье** соединение с SQLite в обход Spring (P0-5).
Планировщик стартует после `SpringApplication.run`, но с `initialDelay = 0`: первая
проверка идёт одновременно с поднятием контекста и регистрацией бота.

**Проблема 2. Спам уведомлений.** Если порог достигнут, `getMileageReplace()` каждые
1 час отправляет «Пора менять масло» заново — бесконечно, без флага «уже уведомили».
После рестарта — снова. Нет способа «заглушить» уведомление, кроме ручной установки
нового порога.

**Проблема 3. Тихая остановка.** `ScheduledExecutorService.scheduleAtFixedRate`
**отменяет задачу при первом же выброшенном исключении** (это поведение JDK).
Любая ошибка Starline/SQLite (P0-7) означает: напоминания о замене масла больше
не придут до перезапуска приложения, и никто об этом не узнает — логирования нет.

**Проблема 4. Поток не daemon.** `Executors.newScheduledThreadPool(1)` создаёт
non-daemon поток, который не закрывается при остановке контекста: JVM может не завершиться
(проявляется как «зависание» при Ctrl+C/`docker stop`, см. P2-19).

**Как исправить.** Spring-бин с `@Scheduled`, конфигурируемые задержки, обработка ошибок
внутри задачи, состояние «уже уведомлён» в БД:

```java
// стало (staging, Scheduler.java:85-153 — сокращённо)
@Component
public class Scheduler {
    @Scheduled(initialDelayString = "${app.mileage-check.initial-delay-ms:600000}",
               fixedDelayString   = "${app.mileage-check.period-ms:3600000}")
    public void checkMileageThresholds() {
        try {
            ... // проверка порогов и уведомление в telegram.notify-chat-id
        } catch (StarlineApiException e) {
            log.error("Проверка порогов пропущена: не удалось получить пробег", e);
            // не пробрасывать: иначе следующая проверка не запустится
        }
    }
}
```

Для дедупликации уведомлений — таблица `notifications` (engine/transmission + порог +
дата отправки) или поле `notified_at` в `engine`/`transmission`.

**Статус.** ✅ В staging `Scheduler` — `@Component` с `@Scheduled`
(`Scheduler.java:41-42,85-88`), `fixedDelay` вместо `fixedRate` (наложение запусков
исключено), ошибки не пробрасываются из задачи (`:95-102`), `AutoHelperBot` содержит
только `SpringApplication.run` + `@EnableScheduling` (`AutoHelperBot.java:23-30`),
дедупликация уведомлений — `notifiedThresholds` (`Scheduler.java:63,142-146`).
Остаток: дедупликация хранится в памяти, поэтому после рестарта возможен один повтор
уведомления; для «один раз навсегда» нужен флаг в БД.

---

## 3. P1 — важно

### P1-9. ApiStarline: 4 запроса авторизации на каждую команду, нет кэша и обработки 401

**Где:** `src/main/java/com/example/autoHelperBot/service/ApiStarline.java:31-39`, вызовы —
`TelegramBot.java:142,149,162,175`, `Scheduler.java:45-46`.

```java
// было (ApiStarline.java:31-39)
public static String getCookie() {
    String md5Secret = md5ApacheExample(APP_SECRET);
    String code = getCode(APP_ID, md5Secret);
    String token = getToken(APP_ID, md5ApacheExample(APP_SECRET + code));
    String slidToken = userLogin(token, USER_EMAIL, USER_PASS);
    return authSlid(slidToken);
}
```

**Проблема.** Каждая команда `/mileage`, `/engine`, `/trans`, `/errors` и каждый час
планировщик заново проходят цепочку `getCode → getToken → user/login → auth.slid` —
4 последовательных HTTP-запроса к Starline **плюс** целевой запрос. Cookie `slnet`
не кэшируется. При этом `authSlid` может вернуть `null` (если в заголовке нет `slnet`),
и тогда следующий запрос уйдёт с `Cookie: slnet=null` (`getParams`, строка 45) — вместо
понятной ошибки получим `401` и `RuntimeException` без контекста (строка 62). Обработки
`401`/истечения cookie нет: после протухания cookie бот будет падать на каждой команде.

**Почему это плохо.** Задержка команды — 4 лишних round-trip (на мобильном интернете это
секунды), повышенная нагрузка и риск temporary-ban на стороне Starline, лишние запросы
в логах. Отсутствие кэша и обработки `401` — гарантированные сбои после истечения сессии.

**Как исправить.** Spring-бин с кэшем cookie, проверкой `null`, повтором авторизации
один раз при `401`:

```java
// стало (staging, ApiStarline.java:177-193,328-348 — сокращённо)
private String getCookie() {
    String cookie = cachedCookie;
    if (cookie != null && Instant.now().isBefore(cookieObtainedAt.plus(COOKIE_TTL))) {
        return cookie;                     // типичный путь: 0 HTTP-запросов
    }
    synchronized (authLock) { ... cachedCookie = authenticate(); return cachedCookie; }
}

private JSONObject fetchDeviceJson(String path, String operation) {
    for (int attempt = 1; attempt <= 2; attempt++) {
        HttpResponse<String> response = execute(get(uri, getCookie()), operation);
        if (response.statusCode() == 401 || response.statusCode() == 403) {
            invalidateCookie();            // сессия истекла — авторизуемся заново
            continue;
        }
        ...
    }
}
```

**Статус.** ✅ В staging `ApiStarline` — `@Service` с кэшем cookie на 10 минут
(`ApiStarline.java:82,177-193`), сбросом кэша и однократным повтором запроса при
`401/403` (`:328-348`); `null`-cookie невозможен — `authSlid` бросает
`StarlineApiException`, если cookie не пришла (`:304-311`).

---

### P1-10. HTTP-код продублирован в 5 методах; нет таймаутов; Scanner не закрывается; секреты в query string

**Где:** `ApiStarline.java:42-64` (`getParams`), `:66-116` (`getErrors`), `:118-128`
(`getCode`), `:130-140` (`getToken`), `:142-179` (`userLogin`), `:181-223` (`authSlid`).

**Проблема.**

1. Один и тот же паттерн `HttpURLConnection + Scanner + StringBuilder` скопирован 5+ раз;
   `getCode`/`getToken` вообще используют `url.getContent()` (строки 121, 133) без проверки
   HTTP-статуса и **без закрытия** `InputStream`.
2. Ни один запрос не задаёт `connectTimeout`/`readTimeout`. Зависший Starline блокирует
   поток long polling (и поток планировщика) навсегда.
3. `getCode`/`getToken` передают `APP_SECRET`/`APP_ID` в **query string**
   (строки 120, 132): URL целиком пишется в логи прокси, CDN, IDE HTTP-клиента и
   `server.log` Starline. Это второй канал утечки секрета (после P0-1).
4. Тело ответа читается `Scanner`, который не закрывается в `getCode`/`getToken` —
   утечка файловых дескрипторов/соединений.
5. Код ошибки в сообщении — «голый» `RuntimeException("Failed : HTTP error code : " + code)`
   без указания метода/URL (утечка секретов в сообщение тоже возможна).

**Почему это плохо.** Копипаста → расхождения в поведении при правках; отсутствие таймаутов
→ «залипший» бот; секреты в URL → утечка помимо git; утечка `Scanner` → постепенное
исчерпание дескрипторов.

**Как исправить.** Один HTTP-клиент (`java.net.http.HttpClient` из `AppConfig` в staging),
один метод-обёртка, таймауты, коды ошибок в теле/заголовке, а не в URL:

```java
// стало (staging, config/AppConfig.java:36-42)
@Bean
public HttpClient starlineHttpClient() {
    return HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
}
```

```java
// стало (предложение): единая обёртка
private String get(String path) {
    HttpRequest req = HttpRequest.newBuilder(URI.create(BASE_URL + path))
            .timeout(Duration.ofSeconds(20))
            .header("Cookie", "slnet=" + cookie()).GET().build();
    HttpResponse<String> resp = httpClient.send(req, BodyHandlers.ofString());
    if (resp.statusCode() != 200) throw new StarlineApiException(path, resp.statusCode());
    return resp.body();
}
```

**Статус.** ✅ В staging HTTP-код сведён к `get()`/`execute()`/`parseJson()`
(`ApiStarline.java:361-404`), клиент общий и с таймаутами (`AppConfig.java:36-42`),
`Scanner` не используется, секреты не попадают в сообщения об ошибках. Остаточный риск:
`getCode`/`getToken` по требованиям самого Starline передают `appId`/MD5-секрет
в query string (`ApiStarline.java:226-229,244-247`) — эти URL нельзя логировать;
в коде логирования URL нет, правило нужно сохранить.

---

### P1-11. @SneakyThrows, RuntimeException без контекста, нет логирования и тестов

**Где:** `@SneakyThrows` — `TelegramBot.java:38`, `ApiStarline.java:41,66,118,130,142,181`,
`Scheduler.java:49`; `RuntimeException` — `TelegramBot.java:97,108`,
`ApiStarline.java:62,114,177,221`, `BotInitializer.java:28`; логирование отсутствует
целиком (нет `Logger`, `System.out` тоже нет — проверено поиском по `src`).

**Проблема.** `@SneakyThrows` скрывает checked-исключения (`IOException`, `SQLException`)
и превращает их в невидимые для компилятора `throw`; `RuntimeException("Что-то пошло
не так")` в `TelegramBot.java:97,108` не содержит ни причины, ни контекста; исключения
в обработчике обновлений уходят в библиотеку telegrambots, где только печатаются в stderr
(и то не всегда). В проекте нет ни одного теста: `src/test` отсутствует (проверено).

**Почему это плохо.** Когда бот «молчит», нет ни строчки с причиной: ни какой запрос упал,
ни какой чат, ни какой пользователь. Без логов и тестов любое исправление — угадывание;
регрессии не отлавливаются.

**Как исправить.** SLF4J (Spring Boot даёт его через `spring-boot-starter`), собственные
исключения (`DatabaseException`, `StarlineApiException` уже добавлены в staging),
логирование на границах, `@SneakyThrows` убрать:

```java
// было (TelegramBot.java:96-98)
try { ... } catch (ParseException e) { throw new RuntimeException("Что-то пошло не так"); }

// стало (предложение)
private static final Logger log = LoggerFactory.getLogger(TelegramBot.class);
...
try {
    ...
} catch (DatabaseException e) {
    log.error("Не удалось обработать команду chatId={}, command={}", chatId, command, e);
    sendMessage(chatId, "Внутренняя ошибка, попробуйте позже.");
}
```

Тесты минимум: `SQLiteHelper` на временной БД (JUnit 5 + `@TempDir`), `TelegramBot`
с моками `ApiStarline`/`SQLiteHelper`, `Scheduler` с фиксированными порогами.
Интеграционные — с WireMock для Starline (см. раздел 7).

**Статус.** ✅ В staging добавлены SLF4J-логгеры (`TelegramBot.java:55`,
`Scheduler.java:44`, `ApiStarline.java:66`, `SQLiteHelper.java:57`,
`BotInitializer.java:39`), собственные исключения вместо «голых» `RuntimeException`
и первые тесты (`src/test/java/.../SQLiteHelperTest.java`, `DateTimesTest.java`,
`PropertiesBindingTest.java`), а также CI-workflow с прогоном `mvn clean verify`
и проверкой отсутствия секретов (`.github/workflows/ci.yml`). Остаток: нет тестов
на `TelegramBot`/`Scheduler`/`ApiStarline` — см. раздел 7, п. 2.

---

### P1-12. TelegramBot: чужой ParseException, проглоченные TelegramApiException, дублирование веток

**Где:** `src/main/java/com/example/autoHelperBot/service/TelegramBot.java`

- `:7` — `import org.springframework.expression.ParseException;` (импортирован класс
  Spring Expression Language, а не `java.text.ParseException`) — `catch` на строках 96 и 107
  ловит исключение, которое здесь **никогда не бросается**;
- `:189-192` — `catch (TelegramApiException ignored) {}`: любая ошибка отправки сообщения
  (бот заблокирован пользователем, текст пустой, превышен лимит 4096, `429 Too Many Requests`)
  молча теряется;
- `:92-111` — ветка `default` и ветка «не команда» содержат **один и тот же код**;
- `:120,125,141,148,161,174,185` — параметры `Long` вместо `long`: лишняя упаковка,
  возможен `NPE` при `null`, `Objects.equals` для сравнения строк;
- `:38` — `@SneakyThrows` на переопределённом методе, который не объявляет checked-исключений.

**Почему это плохо.** Пользователь, отправивший команду, при сбое Telegram API **не получает
ответа вообще** — выглядит как «бот сломался». Ошибки не видны ни в логах, ни в метриках.
Дублирование веток гарантирует, что при правке одну из них забудут.

**Как исправить.** Объединить ветки, ловить `TelegramApiException` с логированием и
повтором/уведомлением, использовать `long`, убрать неверный импорт:

```java
// было (TelegramBot.java:185-193)
private void sendMessage(Long chatId, String textToSend) {
    SendMessage m = new SendMessage();
    m.setChatId(String.valueOf(chatId));
    m.setText(textToSend);
    try { execute(m); } catch (TelegramApiException ignored) { }
}

// стало (staging, TelegramBot.java:330-341)
public void sendMessage(long chatId, String text) {
    SendMessage message = new SendMessage();
    message.setChatId(String.valueOf(chatId));
    message.setText(limitLength(text));
    try {
        execute(m);
    } catch (TelegramApiException e) {
        log.error("Не удалось отправить сообщение в чат {}", chatId, e);
    }
}
```

Также объединить `default` и «не команду» в один метод `replyUnknown(chatId, text)`.

**Статус.** ✅ В staging `TelegramBot` переписан: `ParseException` не импортируется,
`TelegramApiException` логируется (`TelegramBot.java:336-340`), `handleMessage()` возвращает
текст ответа и отправляется он в одном месте (`:119-137`), параметры — `long`
(`:107,330`), ошибки Starline/БД превращаются в понятные ответы (`:122-132`).

---

### P1-13. Нет авторизации: любой пользователь меняет пороги; таблица admins мёртвая

**Где:** `TelegramBot.java:61-101` (команды `/engine`, `/trans` доступны всем),
`SQLiteHelper.java:67-76` (`insertAdmins` никогда не вызывается — проверено поиском),
`Constants.java:6` (`USER_ID` не используется), DDL `admins` в закоммиченной БД.

**Проблема.** Бот не проверяет, кто отправил команду: любой, кто знает `@username` бота,
может установить порог замены масла (и тем самым сломать напоминания владельцу). Таблица
`admins` и метод `insertAdmins` существуют, но не используются — это мёртвый код,
создающий иллюзию «авторизация есть».

**Почему это плохо.** Бот привязан к одному автомобилю (см. README staging: «рассчитан
на один автомобиль»), поэтому один посторонний пользователь ломает единственный сценарий.
Для публичного бота это ещё и спам в БД.

**Как исправить.** Белый список chat id из конфигурации (в staging уже есть
`TelegramProperties.allowedChatIds()` — `config/TelegramProperties.java:36-53`);
если список пуст — разрешать всем (обратная совместимость); иначе отвечать «Нет доступа»
и логировать попытку. Для нескольких пользователей — таблица `admins` как источник прав.

```java
// стало (staging, TelegramBot.java:359-361)
private boolean isChatAllowed(long chatId) {
    return allowedChatIds.isEmpty() || allowedChatIds.contains(chatId);
}
```

**Статус.** ✅ В staging белый список работает: `isChatAllowed()` (`TelegramBot.java:359-361`),
набор строится один раз в конструкторе (`:82`), отклонённый чат получает «Нет доступа»
и запись в лог (`:113-117`). Таблица `admins`/`insertAdmin` осталась зарезервированной
под будущее (`SQLiteHelper.java:190-201`) — это осознанное решение, а не мёртвый код.

---

### P1-14. Команды в группе (`/engine@Бот 8000`) не распознаются

**Где:** `TelegramBot.java:55-61`.

```java
// было
if (messageText.startsWith("/")) {
    String command = messageText.split(" ")[0];   // "/start@AutoHelperQashqaiBot"
    ...
    switch (command) { case "/start" -> ... }
}
```

**Проблема.** В групповых чатах Telegram присылает команды в виде
`/start@AutoHelperQashqaiBot` — `split(" ")[0]` оставляет `@username` в строке команды,
`switch` не находит совпадения, и запрос уходит в ветку `default` («Я не знаю что такое…»).
Бот при этом используется именно в группе: chat id уведомлений отрицательный
(`Scheduler.java:37,40`), то есть группа — штатный сценарий.

**Почему это плохо.** В группе перестают работать **все** команды. Это же ломает
`/engine 8000` при нескольких пробелах или неразрывном пробеле.

**Как исправить.** Отрезать суффикс `@botname` и нормализовать пробелы:

```java
// стало (staging, TelegramBot.java:156-166)
String command = text.split("\\s+", 2)[0];        // "/engine@AutoHelperQashqaiBot"
String argument = text.length() > command.length()
        ? text.substring(command.length()).trim() : "";
int mentionIndex = command.indexOf('@');
if (mentionIndex > 0) { command = command.substring(0, mentionIndex); }   // "/engine"
```

**Статус.** ✅ В staging суффикс `@botname` отрезается (`TelegramBot.java:57-58,162-166`),
команда и аргумент разбираются через `split("\\s+", 2)` (`:156-160`).

---

### P1-15. Нет валидации аргумента: отрицательные и огромные значения включают ложные уведомления

**Где:** `TelegramBot.java:72-82`, `:201-208` (`isInteger`), `:148-172`
(`addMilEnginCommandReceived`/`addMilTransCommandReceived`).

**Проблема.** `isInteger()` пропускает `-5000`, `0`, `2147483647` и `+8000`. Далее
`nextReplyOilMileage = currentMileage + mileageReplacement` (строки 152, 165) без проверки
диапазона. `/engine -5000` устанавливает порог **ниже** текущего пробега → планировщик
сразу присылает «Пора менять масло» и повторяет это каждый час (P0-8). `2147483647 + пробег`
даёт переполнение `int` (отрицательный порог) — то же самое. `+8000` парсится, но
`isInteger` формально пропускает знак.

**Почему это плохо.** Пользовательская ошибка ввода превращается в поток ложных
уведомлений, который нельзя остановить иначе как новым `/engine`. Владелец может
воспринять это как поломку бота.

**Как исправить.** Валидировать диапазон (например, 100…100 000 км), отклонять
отрицательные/нулевые и переполнение, считать в `long`:

```java
// стало (предложение)
private static final int MIN_INTERVAL_KM = 100;
private static final int MAX_INTERVAL_KM = 100_000;

OptionalInt parseInterval(String arg) {
    if (!arg.matches("\\d{1,6}")) return OptionalInt.empty();
    int value = Integer.parseInt(arg);
    return value >= MIN_INTERVAL_KM && value <= MAX_INTERVAL_KM
            ? OptionalInt.of(value) : OptionalInt.empty();
}
```

**Статус.** 🟡 В staging добавлена проверка «положительное целое»
(`TelegramBot.java:439-448`), отрицательные и нулевые значения отклоняются.
Остаток: нет верхней границы — `/engine 2147483647` переполнит
`currentMileage + intervalKm` (`:257-259`); рекомендация про диапазон
100…100 000 км пока не реализована.

---

### P1-16. Дублирование формата даты и часового пояса; время в поясе сервера

**Где:** `TelegramBot.java:195-199`, `ApiStarline.java:100-102` (пояс `Asia/Barnaul`),
`:229-233`. Итого **три места в двух классах** (в аудите было «три класса» — уточнено
по коду: форматтеры в `TelegramBot` и `ApiStarline`, пояс — в `ApiStarline`).

```java
// было (TelegramBot.java:195-199 и ApiStarline.java:229-233 — копия)
private String getCurrentDateTime() {
    LocalDateTime now = LocalDateTime.now();
    DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss");
    return now.format(formatter);
}
```

**Проблема 1.** Копипаста: формат `dd-MM-yyyy HH:mm:ss` и пояс `Asia/Barnaul` в трёх
местах; изменение формата требует правок в нескольких файлах, легко получить расхождение
между ответом бота и записью в БД.

**Проблема 2.** `LocalDateTime.now()` использует **пояс сервера**, а не настроенный:
на сервере в UTC записи в `requests`/`engine` будут на 7 часов отличаться от ответов бота,
а ошибки OBD форматируются в `Asia/Barnaul` — то есть в одном приложении живут два времени.

**Проблема 3.** `DateTimeFormatter` создаётся на каждый вызов (мелочь, но в горячем пути).

**Как исправить.** Единый потокобезопасный компонент (staging: `util/DateTimes.java` +
бин в `config/AppConfig.java:54-65`), время считать через `Instant` в настроенном поясе:

```java
// стало (staging, util/DateTimes.java:35-52)
public DateTimes(ZoneId zone) {
    this.localFormatter = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss").withZone(zone);
}
public String now() { return localFormatter.format(Instant.now()); }
```

```java
// стало (staging, config/AppConfig.java:54-65)
@Bean
public DateTimes dateTimes(StarlineProperties p) { return new DateTimes(ZoneId.of(p.zoneId())); }
```

**Статус.** ✅ В staging `TelegramBot`/`ApiStarline` используют внедрённый `DateTimes`
(`TelegramBot.java:260,350`; `ApiStarline.java:147,154-156`), дублирующие
`getCurrentDateTime()` удалены, пояс настраивается через `starline.zone-id`
(`AppConfig.java:54-65`).

---

### P1-17. pom: commons-codec не объявлен; неиспользуемые зависимости; Lombok 1.18.26 на JDK 21+

**Где:** `pom.xml`

- `:5` в `ApiStarline.java` — `org.apache.commons.codec.digest.DigestUtils`, но в `pom.xml`
  зависимости `commons-codec` **нет** (`pom.xml:32-84`): класс приходит транзитивно
  от другой библиотеки. Обновится транзитивная зависимость — сборка сломается.
- `:68-72` — `gson`, ни разу не используется; `:80-83` — `hibernate-community-dialects`
  (ORM нет, диалект не нужен); `:38-41` — `spring-boot-starter-web` поднимает Tomcat,
  хотя бот работает на long polling и HTTP-эндпоинтов нет.
- `:56-60` — Lombok закреплён версией `1.18.26`; на JDK 21+ это даёт
  `NoSuchFieldError: JCTree$JCImport` (Lombok не умеет новый AST). Spring Boot 3.4.2
  сам управляет версией Lombok — явная версия только вредит.

**Почему это плохо.** Неявная зависимость от `commons-codec` — мина замедленного действия:
`mvn dependency:tree` покажет её источник, но никто не гарантирует, что он не изменится.
Лишние зависимости увеличивают jar (70 МБ), поверхность атаки и время сборки. Lombok
1.18.26 блокирует переход на JDK 21/23, который нужен для актуальных Spring Boot.

**Как исправить.**

```java
// было (ApiStarline.java:5, 225-227)
import org.apache.commons.codec.digest.DigestUtils;
private static String md5ApacheExample(String text) { return DigestUtils.md5Hex(text); }

// стало: без внешней зависимости (staging: plan)
private static String md5(String text) {
    try {
        byte[] hash = MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash);
    } catch (NoSuchAlgorithmException e) {
        throw new IllegalStateException("MD5 недоступен", e);
    }
}
```

```xml
<!-- было (pom.xml:56-60) -->
<dependency>
  <groupId>org.projectlombok</groupId>
  <artifactId>lombok</artifactId>
  <version>1.18.26</version>
  <scope>provided</scope>
</dependency>
<!-- стало: версией управляет spring-boot-starter-parent -->
<dependency>
  <groupId>org.projectlombok</groupId>
  <artifactId>lombok</artifactId>
  <optional>true</optional>
</dependency>
```

Удалить `gson`, `hibernate-community-dialects`, `spring-boot-starter-web` (если не появятся
эндпоинты); при необходимости оставить только `spring-boot-starter` + `telegrambots` +
`org.json` + `sqlite-jdbc` (+ `actuator`, см. P2-26).

**Статус.** ✅ В staging `pom.xml` переписан: Lombok, gson, `hibernate-community-dialects`
и `spring-boot-starter-web` удалены, MD5 считается через `MessageDigest`
(`ApiStarline.java:446-462`), версиями управляет Spring Boot parent (`pom.xml:10-33,68-80`).

---

### P1-18. SQLite без WAL и busy_timeout при двух пишущих потоках

**Где:** `SQLiteHelper.java:13`, режим соединения по умолчанию (rollback journal),
`autoCommit` включён; планировщик и long polling пишут параллельно.

**Проблема.** В режиме `journal_mode=DELETE` каждая запись блокирует файл целиком;
при совпадении записи из потока бота и чтения из планировщика SQLite возвращает
`SQLITE_BUSY: database is locked`. `busy_timeout` не задан (по умолчанию 0 мс —
сразу ошибка). Добавляет масла в огонь общее соединение (P0-5).

**Почему это плохо.** Записи теряются (и молча — из-за `catch (SQLException ignored)`),
причём именно под нагрузкой: чем активнее бот, тем чаще. Режим WAL как раз рассчитан
на «много читателей + один писатель» и убирает большинство таких конфликтов.

**Как исправить.** При открытии соединения:

```sql
PRAGMA journal_mode = WAL;
PRAGMA busy_timeout = 5000;
PRAGMA synchronous = NORMAL;
```

и один писатель (единственный Spring-бин `SQLiteHelper` с соединением на операцию
или пулом на 1 соединение + `synchronized`/`ReentrantLock` вокруг записи).

**Статус.** ✅ В staging WAL и `busy_timeout=5000` выставляются при открытии каждого
соединения (`SQLiteHelper.java:64-67,124-131`), каждое соединение живёт одну операцию.

---

## 4. P2 — желательно

### P2-19. Нет graceful shutdown

**Где:** `Scheduler.java:21-23` (`Executors.newScheduledThreadPool(1)`),
`AutoHelperBot.java:14-17`; соединение SQLite не закрывается; HTTP-клиент не имеет
`close()` в старом коде.

**Проблема.** Поток планировщика — non-daemon; при остановке контекста Spring (SIGTERM,
Ctrl+C, `docker stop`) он не прерывается, JVM может не завершиться. Незаписанные данные
не сбрасываются, соединение не закрывается.

**Почему это плохо.** Деплой/перезапуск «подвисает», контейнер убивается по таймауту
(KILL), БД остаётся с незавершёнными транзакциями.

**Как исправить.** Spring-бин с `@Scheduled` (P0-8) + `@PreDestroy`:
закрыть пул/соединения, дождаться завершения задачи; в `application.properties` —
`spring.lifecycle.timeout-per-shutdown-phase` и `server.shutdown=graceful` (если появится web).

**Статус.** ✅ В staging кастомный `ScheduledExecutorService` удалён (расписание — Spring
`@Scheduled`), соединения БД закрываются на каждой операции через `try-with-resources`,
поэтому «висящего» non-daemon потока больше нет. Явного `@PreDestroy` нет — для текущего
набора ресурсов он не требуется; при добавлении пула HTTP/БД его нужно будет добавить.

---

### P2-20. Пробеги и пороги хранятся в TEXT, парсинг при каждом чтении

**Где:** схема в `db_auto_helper.db` (`oil_change_mileage text`, `mileage_replacement text`),
`SQLiteHelper.java:30-40,100-108`, `Scheduler.java:30-34`, `TelegramBot.java:152,165`.

**Проблема.** Числовые значения хранятся строками; каждый читатель делает
`Integer.parseInt(...)` без проверки формата. Мусор в БД (или `null`) → `NumberFormatException`
в планировщике (P0-7). Сравнение порогов в SQL невозможно без `CAST`.

**Почему это плохо.** Слабая типизация переносит ошибки из БД в код; сравнение в SQL
(`WHERE mileage_replacement <= :current`) становится невозможным без приведения типов.

**Как исправить.** В новой схеме — `INTEGER NOT NULL` для пробегов; на входе валидировать
(P1-15); при миграции старой БД — `CAST` с логированием отброшенных строк.

**Статус.** ⏳ DDL в staging всё ещё объявляет пробеги как `TEXT` (`Constants.java:46-58`);
чтение защищено `OptionalInt` (P0-7), но тип колонок не изменён.

---

### P2-21. Метаданные pom: artifactId helper1, пустые licenses/developers/scm, нет лицензии

**Где:** `pom.xml:12` (`artifactId helper1` при `name auto-helper`), `:16` (`<url/>`),
`:17-19` (`<license/>`), `:20-22` (`<developer/>`), `:23-28` (пустые `scm`),
`:15` — `description "Demo project for Spring Boot"`.

**Проблема.** Артефакт называется `helper1`, а проект — `auto-helper`; пустые секции
метаданных валидны для Maven, но бессмысленны; лицензия не указана, хотя репозиторий
публичный.

**Почему это плохо.** `target/helper1-0.0.1-SNAPSHOT.jar` сбивает с толку; потребители
не знают, можно ли использовать код; `mvn deploy` в публичный репозиторий был бы
невозможен без метаданных.

**Как исправить.** `artifactId` → `auto-helper`, заполнить `description`, `url`
(репозиторий), `licenses` (например, MIT/Apache-2.0 — на усмотрение автора), `developers`,
`scm` (connection/developerConnection/url); добавить файл `LICENSE`.

**Статус.** 🟡 В staging исправлено главное: `artifactId` → `auto-helper`
(`pom.xml:22`), jar называется `auto-helper-*.jar`, пустые теги
`licenses`/`developers`/`scm` удалены. Не сделано: метаданные не заполнены
(лицензия, автор, SCM-ссылки), файла `LICENSE` нет.

---

### P2-22. Устаревшие и «плавающие» версии зависимостей

**Где:** `pom.xml:49-53` (`telegrambots 6.5.0`), `:62-66` (`org.json 20220924`),
`:68-72` (`gson 2.8.9`), `:74-78` (`sqlite-jdbc 3.48.0.0`), Lombok (P1-17).

**Проблема.** `telegrambots 6.5.0` (2023) устарел: в 7.x изменился API, но и в 6.x вышли
патчи; `org.json 20220924` и `gson 2.8.9` — старые версии с известными исправлениями
в более новых. `spring-boot-starter-web`/`hibernate` — см. P1-17.

**Почему это плохо.** Накопленные CVE и несовместимость с новыми JDK; обновление
«пачкой» через год будет дороже.

**Как исправить.** Поднять `telegrambots` до актуальной 6.9.x (минимальные правки API)
или спланировать 7.x; `telegrambots-longpolling` + `telegrambots-client` в 7.x;
обновлять `org.json`/`gson` (или убрать gson) через Renovate/Dependabot.

**Статус.** ⏳ В staging версии не менялись: `telegrambots 6.5.0`, `org.json 20220924`,
`sqlite-jdbc 3.48.0.0` (`pom.xml:30-32`); gson удалён в рамках P1-17.

---

### P2-23. Мёртвый код и лишние аннотации

**Где:** `ApiStarline.java:27` (`@AllArgsConstructor` при отсутствии полей экземпляра и
статических методах; конструктор не используется); `BotConfig.java:10`
(`@PropertySource("application.properties")` дублирует загрузку Spring Boot и не поддерживает
профили/YAML); `AutoHelperBot.java:11` (`@ComponentScan(basePackages=...)` избыточен при
`@SpringBootApplication`); `SQLiteHelper.java:67-76` (`insertAdmins` мёртв);
`TelegramBot.java:38` (`@SneakyThrows` на override).

**Проблема.** Код вводит в заблуждение: `@AllArgsConstructor` намекает на DI, которого нет;
`@PropertySource` может «перебить» профильную конфигурацию; `insertAdmins` создаёт
иллюзию админки (P1-13).

**Почему это плохо.** Читатель тратит время на разбор несуществующих механизмов;
`@PropertySource` — реальный источник трудноуловимых багов с профилями.

**Как исправить.** Удалить `@AllArgsConstructor` и `BotConfig` (заменить `BotProperties`),
убрать `@ComponentScan`, `insertAdmins` либо реализовать в рамках авторизации (P1-13),
либо удалить; утилитарные классы — `final` + приватный конструктор (staging: `Constants.java:20-22`).

**Статус.** ✅ В staging `BotConfig` и `@AllArgsConstructor` удалены, `@ComponentScan`
убран (`AutoHelperBot.java:23-25`), `insertAdmin` документирован как зарезервированный
(`SQLiteHelper.java:190-201`).

---

### P2-24. Длинные сообщения (> 4096 символов) не обрезаются

**Где:** `TelegramBot.java:174-183` (`errorsCommandReceived`), `:185-193` (`sendMessage`).

**Проблема.** Telegram ограничивает текст сообщения 4096 символами. Список ошибок OBD
собирается в один `StringBuilder` (`ApiStarline.java:91-111`) и отправляется целиком;
при большом числе ошибок Telegram отвечает `400`, исключение проглатывается — пользователь
не видит **ничего**.

**Почему это плохо.** Чем больше проблем с автомобилем, тем вероятнее, что бот «промолчит».

**Как исправить.** Ограничить длину (staging уже добавил константу
`Constants.TELEGRAM_MAX_MESSAGE_LENGTH = 4096`, `specs/Constants.java:86`) и разбивать
длинный текст на части:

```java
private void sendLongMessage(long chatId, String text) {
    int max = TELEGRAM_MAX_MESSAGE_LENGTH - 100;
    for (int i = 0; i < text.length(); i += max) {
        sendMessage(chatId, text.substring(i, Math.min(text.length(), i + max)));
    }
}
```

**Статус.** ✅ В staging длина ограничивается в `limitLength()`
(`TelegramBot.java:421-431`) с пометкой «сообщение обрезано»; длинный список ошибок
доходит до пользователя. Разбиение на несколько сообщений (вариант выше) — возможное
улучшение, но не обязательное.

---

### P2-25. README 13 байт, нет документации по конфигурации и секретам

**Где:** `README.md` оригинала — одна строка `# auto-helper`; документации по переменным
окружения, запуску и секретам нет; `docs/SECRETS.md` отсутствует.

**Проблема.** Пользователь не знает, какие переменные задать, как запустить, как
обращаться с секретами. Для репозитория, который к тому же содержал секреты, отсутствие
регламента — причина повторной утечки.

**Почему это плохо.** Каждый новый участник (и сам автор через полгода) повторяет одни
и те же ошибки; поддержка проекта дорожает.

**Как исправить.** README с быстрым стартом, таблицей переменных, схемой БД и команд;
`docs/SECRETS.md` с регламентом (хранение, ротация, вычистка истории); `.env.example`
(в staging уже есть). В staging README уже переписан (259 строк) — осталось добавить
`docs/SECRETS.md`, на который README ссылается.

**Статус.** ✅ В staging README переписан (259 строк), добавлены `.env.example`,
`application-local.properties.example` и `docs/SECRETS.md` (регламент хранения, ротации
и очистки истории), на который ссылаются README, `.env.example` и
`BotInitializer.java:96`.

---

### P2-26. Нет health/metrics (actuator) и структурированных логов

**Где:** `pom.xml` (нет `spring-boot-starter-actuator`), логирование отсутствует (P1-11);
`spring-boot-starter-web` при этом есть, но эндпоинтов нет.

**Проблема.** Невозможно узнать, жив ли бот, когда была последняя успешная проверка
Starline, сколько ошибок БД. Логи — только стандартный вывод Spring Boot без контекста
(пользователь/команда/длительность).

**Почему это плохо.** Инциденты обнаруживаются пользователем («бот молчит»), а не
мониторингом; разбор занимает часы.

**Как исправить.** `spring-boot-starter-actuator` + `/actuator/health` (`health` с
индикатором БД и планировщика), метрики Micrometer (`mileage_check_success_total`,
`starline_request_seconds`), JSON-логи через `logback-spring.xml`, MDC с `chatId`.

**Статус.** ⏳ Actuator в `pom.xml` отсутствует; логи есть (SLF4J), но без метрик,
healthcheck и MDC.

---

### P2-27. Нет резервного копирования БД и миграции данных из старой db_auto_helper.db

**Где:** `Constants.java:11`, отсутствие кода миграции/бэкапа.

**Проблема.** Рабочая БД — один файл без бэкапов. При переходе на новую схему (P0-6)
историю `engine`/`transmission`/`errors` нужно перенести из старого файла, иначе пороги
замены масла потеряются; кода для этого нет.

**Почему это плохо.** Потеря файла = потеря истории и текущих порогов; миграция «руками»
чревата ошибками (данные в TEXT, P2-20).

**Как исправить.** Одноразовый `MigrationRunner` (проверяет `PRAGMA user_version`,
переносит `INSERT ... SELECT` из старой БД, логирует количество строк); ежедневный
бэкап `VACUUM INTO 'backup/auto_helper-YYYYMMDD.db'` по расписанию или внешним cron.

**Статус.** ⏳ Кода миграции/бэкапа нет. Важно: при удалении `db_auto_helper.db`
из репозитория (P0-3) историю порогов нужно перенести в новую БД до первого запуска.

---

### P2-28. PII в таблице requests хранится бессрочно

**Где:** `SQLiteHelper.java:18-28` (`insertRequests`), таблица `requests`
(закоммиченная БД содержит записи с username и датами).

**Проблема.** Логи пользовательских команд хранятся бесконечно, без политики хранения
и без команды удаления. В связке с публичным репозиторием (P0-3) это уже привело к утечке.

**Почему это плохо.** GDPR/152-ФЗ-подобные требования (минимизация и срок хранения);
при утечке объём раскрытых данных растёт со временем.

**Как исправить.** Ограничить ретенцию (например, 90 дней) задачей раз в сутки:
`DELETE FROM requests WHERE request_time < :cutoff`; хранить минимум PII (не e-mail,
не IP), либо хешировать идентификаторы; задокументировать политику в `docs/SECRETS.md`
или `PRIVACY.md`.

**Статус.** ⏳ Ретенции нет: `logRequest` пишет каждое сообщение
(`SQLiteHelper.java:144-148`), задачи очистки нет.

---

### P2-29. Ошибки OBD вставляются повторно при каждом /errors, таблица растёт

**Где:** `ApiStarline.java:109` (`dbHelper.insertErrors(...)` внутри цикла по ошибкам),
`SQLiteHelper.java:54-65`.

**Проблема.** Каждый вызов `/errors` заново вставляет **все** текущие ошибки, даже если
они уже записаны час назад. Уникального ключа/дедупликации нет. Таблица `errors` растёт
линейно от частоты запросов, а `/errors` — самая частая команда в истории (видно по данным
закоммиченной БД).

**Почему это плохо.** Раздувание БД и замедление выборок; аналитика по ошибкам искажается
дублями.

**Как исправить.** Дедупликация по `(code, timestamp)` через `INSERT ... ON CONFLICT DO
NOTHING` + `UNIQUE(code, timestamp)`; либо вообще не писать ошибки в БД (они нужны только
для показа), либо писать только новые.

**Статус.** ⏳ В staging поведение сохранено осознанно («побочный эффект сохранён
из исходной версии», `ApiStarline.java:130-163`); дедупликации и уникального индекса нет.

---

### P2-30. Нет ограничения частоты команд на пользователя

**Где:** `TelegramBot.java:40-113` (обработчик без ограничений), `ApiStarline.getCookie()`
на каждую команду (P1-9).

**Проблема.** Один пользователь может отправить `/mileage` сотни раз; каждая команда —
5 HTTP-запросов к Starline. Никакого throttle нет.

**Почему это плохо.** Риск temporary-ban от Starline, лишняя нагрузка на бота и БД
(каждая команда пишется в `requests`).

**Как исправить.** Простой in-memory rate limiter (`Map<Long, Deque<Instant>>`, не более
N команд в минуту) с ответом «Слишком часто»; либо bucket4j; метрика отказов.

**Статус.** ⏳ Rate limiting не реализован.

---

## 5. Безопасность: что сделать немедленно

Это не «рекомендации на будущее», а действия **до** любых архитектурных правок.
Порядок важен: сначала перевыпуск секретов (утечка уже состоялась), потом чистка кода
и истории.

### Шаг 1. Перевыпустить токен Telegram-бота (5 минут)

1. Открыть [@BotFather](https://t.me/BotFather), выполнить `/mybots` → выбрать бота
   `@AutoHelperQashqaiBot` → **API Token** → **Revoke current token**.
   Альтернативно: команда `/revoke` → выбрать бота.
2. Старый токен перестаёт работать **немедленно** — бот остановится, пока не будет
   обновлён новый. Это ожидаемо и правильно.
3. Записать новый токен в `BOT_TOKEN` на сервере/в CI (переменная окружения или
   `application-local.properties`, который в `.gitignore`). **Не** в `application.properties`.
4. Проверить, что бот снова отвечает (например, `/start`), и что уведомления планировщика
   ходят (chat id — в `telegram.notify-chat-id`).
5. Проверить настройки бота у @BotFather: `Group Privacy`, `Bot Settings → Group Permissions`,
   активные webhook (`/deletewebhook`, если webhook не использовался), меню команд
   (в меню не должно быть секретов).
6. Если есть подозрение, что токеном пользовались: в Telegram Bot API нет журнала действий,
   поэтому единственная защита — перевыпуск; при необходимости удалить бота и создать нового.

### Шаг 2. Перевыпустить секреты Starline (15–30 минут)

1. Сменить пароль аккаунта Starline в личном кабинете <https://starline-online.ru>.
   `USER_PASS` в коде — не открытый пароль, а хеш, который API принимает в поле `pass`;
   после смены пароля старый хеш перестаёт действовать, новый нужно получить тем же
   способом, каким он был получен изначально (через авторизацию клиента/кабинет и
   пересчёт по документации Starline). Хранить можно только сам хеш, не пароль.
2. В кабинете разработчика <https://developer.starline.ru> перевыпустить/пересоздать
   приложение: получить новый `appId` и `appSecret`. Старый `APP_SECRET` считается
   скомпрометированным навсегда.
3. При необходимости привязать новый `deviceId` или перевыпустить токен устройства
   (телематического блока) по инструкции Starline.
4. Записать новые значения в `STARLINE_APP_ID`, `STARLINE_APP_SECRET`,
   `STARLINE_USER_EMAIL`, `STARLINE_USER_PASS`, `STARLINE_USER_ID`, `STARLINE_DEVICE_ID`,
   `STARLINE_USER_IP` (если нужен).
5. Проверить в кабинете историю операций/привязанных устройств на предмет посторонней
   активности; при сомнениях — отвязать устройство и привязать заново.
6. Учесть, что `user_ip` (в оригинале был зашит в `ApiStarline.java:150`) — не секрет, но
   инфраструктурная привязка: лучше не задавать его вовсе (в staging заголовок отправляется
   только если `STARLINE_USER_IP` задан), чем обновлять при каждом переезде.

### Шаг 3. Убрать БД и секреты из git-истории

Порядок: сначала новый `.gitignore` и `git rm --cached`, затем перезапись истории,
затем force-push. **Сначала сделайте резервную копию репозитория** (клонирование
`--mirror` ниже и есть резервная копия).

```bash
# 0) Резервная копия всего репозитория со всеми ветками
git clone --mirror https://github.com/BOCTOK22rus/auto-helper.git auto-helper-backup.git

# 1) Работаем в зеркале
git clone --mirror https://github.com/BOCTOK22rus/auto-helper.git repo.git
cd repo.git

# 2) Удаляем из ВСЕЙ истории бинарную БД с логами пользователей
git filter-repo --invert-paths --path src/main/db_auto_helper.db --force

# 3) Заменяем значения секретов во всех блобах истории
#    Файл replace.txt: по одной строке на правило, реальные значения НЕ коммитим:
#      <РЕАЛЬНЫЙ_ТОКЕН>==>***REMOVED***
#      <РЕАЛЬНЫЙ_APP_SECRET>==>***REMOVED***
#      <РЕАЛЬНЫЙ_EMAIL>==>***REMOVED***
#      <РЕАЛЬНЫЙ_USER_PASS>==>***REMOVED***
#      <РЕАЛЬНЫЙ_DEVICE_ID>==>***REMOVED***
git filter-repo --replace-text replace.txt --force

# 4) Публикуем переписанную историю
git push --force --all
git push --force --tags

# 5) Удаляем mirror-копию с секретами после проверки
```

Эквивалент через **BFG Repo-Cleaner**:

```bash
java -jar bfg.jar --delete-files db_auto_helper.db repo.git
java -jar bfg.jar --replace-text secrets.txt repo.git   # строки вида old==>***REMOVED***
cd repo.git && git reflog expire --expire=now --all && git gc --prune=now --aggressive
git push --force --all
```

Важные оговорки:

- `filter-repo`/BFG переписывают SHA всех коммитов: форки и чужие клоны разойдутся —
  предупредить всех, у кого есть клон, и попросить переклонировать.
- Force-push в `main`/`add_api` должен быть согласован; после — включить защиту веток
  (см. шаг 4), иначе история снова «уедет».
- **Перевыпуск секретов (шаги 1–2) обязателен независимо от чистки истории**:
  старые значения уже утекли, и вычистка истории не делает их безопасными.
- В публичном репозитории форки остаются со старыми коммитами: удалить форки можно
  только через владельцев/поддержку GitHub; кэшированные представления (cached views)
  GitHub также хранит ограниченное время — при необходимости запросить очистку
  через GitHub Support.
- Проверить другие каналы утечки: релизы и артефакты GitHub Actions (jar с токеном
  внутри), issues/PR/комментарии, gists, скриншоты в README, CI-логи.

### Шаг 4. Включить защиту на GitHub (10 минут)

1. **Secret scanning**: репозиторий → *Settings → Code security and analysis* →
   включить **Secret scanning** (для публичных репозиториев бесплатно).
2. **Push protection**: там же включить **Push protection** — GitHub будет блокировать
   push с распознанными секретами.
3. **Custom patterns**: добавить шаблон для Starline app secret и для токена бота,
   например `bot[0-9]{8,10}:[A-Za-z0-9_-]{35}` (формат токена Telegram), чтобы
   сканирование ловило именно ваши форматы.
4. **Dependabot alerts** + **Dependabot security updates** — включить.
5. **Branch protection** для `main`: запретить force-push и удаление, требовать PR
   и успешный CI; включить *Require status checks*.
6. **GitHub Actions secrets**: все значения — только в *Settings → Secrets and variables
   → Actions*; никаких секретов в `workflow.yml` и логах (маскирование включается
   автоматически только для secrets — не echo-ить их).
7. Проверить, нет ли секретов в **Deploy keys**, **Webhooks** (URL с токеном),
   **GitHub Pages**, **Packages**.

### Шаг 5. Защита от повторения (в репозитории)

- `.gitignore` с `*.db`, `data/`, `.env*`, `application-local.properties`, `target/`,
  `.idea/` (staging: `.gitignore` уже добавлен).
- Pre-commit hook с `gitleaks`/`trufflehog` (локально) и `gitleaks-action` в CI.
- Правило: секреты — только через переменные окружения; в `application.properties`
  только `${ПЕРЕМЕННАЯ:}` (staging уже так).
- `docs/SECRETS.md` — регламент хранения и ротации (staging README на него ссылается;
  файл ещё нужно создать).
- Удалить старые локальные `jar`/`target` с вшитым токеном и пересобрать после ротации.

### Чек-лист «сделано»

- [ ] Токен отозван в @BotFather, новый задан через `BOT_TOKEN`.
- [ ] Пароль Starline сменён, `appSecret`/`appId` перевыпущены, новые значения заданы.
- [ ] `src/main/db_auto_helper.db` удалён из индекса и из всей истории.
- [ ] Значения секретов заменены во всей истории (`filter-repo --replace-text`).
- [ ] Force-push выполнен, ветки защищены, форки/клоны предупреждены.
- [ ] Secret scanning + Push protection + custom patterns включены.
- [ ] Dependabot alerts включены.
- [ ] `.gitignore`, `.env.example`, `docs/SECRETS.md` в репозитории.
- [ ] В `target/` и старых артефактах нет секретов (пересобрано после ротации).
- [ ] Проверены GitHub Actions/релизы/issues/gists на старые значения.

---

## 6. План внедрения

Оценки — для одного разработчика, без учёта времени на согласование с владельцем
Starline/Telegram. Этапы 0–1 выполняются **немедленно и до** остальных работ.

На момент снимка (11:29) бо́льшая часть этапов 2–7 уже выполнена в staging, добавлены
юнит-тесты и CI-сборка (`.github/workflows/ci.yml`), поэтому фактический остаток —
этапы 0–1 (организационные меры) и этап 9 (эксплуатация), а из этапа 8 — расширение
тестов на `TelegramBot`/`Scheduler`/`ApiStarline`. Таблица сохранена как прозрачный
порядок работ.

| Этап | Содержание | Пункты | Оценка | Зависимости/риски |
| --- | --- | --- | --- | --- |
| **0. Ротация секретов** | Отзыв токена, смена пароля Starline, перевыпуск приложения, новые значения в окружении | P0-1, P0-2 | 0,5–1 ч | Бот недоступен до обновления `BOT_TOKEN`; риск блокировки Starline при частых сменах |
| **1. Чистка git** | `.gitignore`, `git rm --cached`, `filter-repo`/BFG, force-push, GitHub Security | P0-1, P0-3 | 2–4 ч + координация | Переписывание SHA, форки, защита веток; **сначала** резервная копия |
| **2. Конфигурация** | `@ConfigurationProperties` (`bot.*`, `starline.*`, `telegram.*`, `app.*`), `application.properties` с плейсхолдерами, валидация на старте | P0-4, P2-21, P2-23 | 0,5–1 день | Частично сделано в staging |
| **3. Слой БД** | `SQLiteHelper`: соединение на операцию/пул, WAL, busy_timeout, DDL при старте, `DatabaseException`, типизированные методы, `OFFSET` fix, `INSERT ... ON CONFLICT` | P0-5, P0-6, P0-7, P1-18, P2-20, P2-29 | 1,5–2 дня | Нужна миграция старой БД (P2-27) |
| **4. Планировщик** | `@Component` + `@Scheduled`, конфигурируемые задержки, обработка ошибок внутри задачи, флаг «уже уведомлён», graceful shutdown | P0-8, P2-19, P2-28 (частично) | 1 день | Зависит от этапа 3 (чтение порогов) |
| **5. Клиент Starline** | Один `HttpClient` с таймаутами, кэш cookie, обработка 401/NPE, единая обёртка запросов, без секретов в URL | P1-9, P1-10 | 1,5–2 дня | Нужны тесты с WireMock; риск изменения API Starline |
| **6. TelegramBot** | Роутер команд: `@mention` в группах, `long`, единый обработчик, логирование `TelegramApiException`, валидация аргументов, белый список chat id, обрезка длинных сообщений | P1-12, P1-13, P1-14, P1-15, P2-24 | 1,5–2 дня | Зависит от этапов 2–5 |
| **7. Сборка и зависимости** | Удалить `commons-codec`-использование, лишние зависимости, поднять `telegrambots`/Lombok, метаданные pom, лицензия | P1-17, P2-21, P2-22, P2-23 | 0,5 дня | Проверить сборку на JDK 17 и 21 |
| **8. Качество** | SLF4J-логи, JUnit-тесты (`SQLiteHelper`, `TelegramBot`, `Scheduler`), WireMock-тесты Starline, GitHub Actions CI, gitleaks | P1-11, P2-25, P2-26 (частично) | 2–3 дня | CI без секретов; тесты на `@TempDir` |
| **9. Эксплуатация** | Actuator health/metrics, бэкап БД, миграция старой БД, `docs/SECRETS.md`, README (staging уже переписан) | P2-25, P2-26, P2-27, P2-28 | 1–2 дня | Нужны решения по хостингу/мониторингу |

**Итого:** примерно **9–13 человеко-дней** на полный цикл; в staging уже закрыта
бо́льшая часть этапов 2–7. Фактический остаток — этапы 0–1 (0,5–1 день + координация
и очистка истории), этап 8 (2–3 дня: CI и недостающие тесты) и этап 9 (1–2 дня).

**Правило приёмки этапа:** код собирается на JDK 17 (`mvn -q clean verify`), существующие
сценарии (пробег, пороги, ошибки, `/requests`, уведомления) проверены вручную в тестовом
чате, новые тесты зелёные, в diff нет секретов (проверка `gitleaks detect`).

---

## 7. Что осталось на будущее

Ниже — направления, которые **не нужны для исправления текущих проблем**, но заметно
улучшат проект после этапов 0–9. Оценки — ориентировочные.

1. **Spring Data JDBC/JPA + Flyway.** Заменить ручной SQL на репозитории и версионированные
   миграции (`V1__init.sql`, `V2__notifications.sql`). Даёт: схему в git, ревью миграций,
   переносимость на PostgreSQL. Оценка: 3–5 дней.
2. **Интеграционные тесты с WireMock и Testcontainers.** WireMock — эмуляция Starline
   (все 4 шага авторизации, 401, таймауты, битые JSON); Testcontainers — реальная БД
   для тестов (PostgreSQL/SQLite в контейнере). Оценка: 2–3 дня.
3. **Docker-образ и docker-compose.** `eclipse-temurin:17-jre`, non-root, healthcheck,
   volume для `data/`, секреты через `--env-file`/Docker secrets. Оценка: 0,5–1 день.
4. **Расширение CI.** Базовый workflow уже добавлен (`.github/workflows/ci.yml`:
   `mvn clean verify` на JDK 17, проверка секретов и закоммиченной БД, артефакт jar).
   Дальше: `gitleaks-action`, матрица JDK 17/21, публикация Docker-образа в GHCR
   по тегу, кэш Maven. Оценка: 0,5–1 день.
5. **Метрики и healthcheck (actuator + Micrometer).** `/actuator/health` с индикаторами
   БД и последнего успешного опроса Starline; метрики `starline_request_seconds`,
   `mileage_check_result`; алерт при `DOWN`. Оценка: 1–2 дня.
6. **Вынос расписания в cron/Quartz.** Вместо `@Scheduled` — внешний cron (systemd timer
   или планировщик), чтобы проверка пробега не зависела от жизни JVM и могла запускаться
   отдельным процессом. Оценка: 1–2 дня.
7. **Интернационализация (i18n).** Все тексты бота — в `messages_ru.properties` (и `_en`),
   `Locale` из настроек чата; сейчас строки зашиты в код. Оценка: 1–2 дня.
8. **Мультиавтомобильность/мультипользовательность.** Сейчас `deviceId` один и пороги
   общие. Таблицы `users`, `vehicles`, `thresholds` с внешними ключами; команды
   `/add_car`, выбор авто; миграция текущих данных в «авто №1». Оценка: 5–8 дней.
9. **Webhook-режим Telegram** вместо long polling. Быстрее реакция, меньше ресурсов;
   требует HTTPS-эндпоинта, `spring-boot-starter-web` снова станет нужен. Оценка: 2–3 дня.
10. **Надёжность клиента Starline.** Resilience4j: retry с экспоненциальной задержкой,
    circuit breaker, кэш (Caffeine) на пробег/ошибки на 1–5 минут, метрики отказов.
    Оценка: 2–3 дня.
11. **Резервное копирование и ротация данных.** Ежедневный `VACUUM INTO` в отдельный
    каталог + ретенция (P2-28); проверка восстановления из бэкапа в CI. Оценка: 1 день.
12. **Наблюдаемость.** JSON-логи, MDC (`chatId`, `command`, `durationMs`), трассировка
    исходящих запросов, дашборд (Grafana/Prometheus). Оценка: 2–3 дня.
13. **Документация API/архитектуры.** `docs/ARCHITECTURE.md` с диаграммой, `docs/SECRETS.md`
    (уже нужен по этапу 1), CONTRIBUTING, шаблон issue/PR. Оценка: 1–2 дня.
14. **Лицензия и публикация.** Выбрать лицензию, заполнить метаданные pom (P2-21),
    добавить CHANGELOG; при желании — публикация в Maven Central (для библиотечной части).
    Оценка: 0,5 дня.

---

## 8. Приложение: как проверялось и снимок состояния

### 8.1. Методика

- Прочитаны все 8 Java-файлов, `pom.xml`, `application.properties`, `README.md` оригинала,
  а также состояние `staging/auto-helper` после переписывания (конфигурации, сервисы
  `Scheduler`/`TelegramBot`/`ApiStarline`, `SQLiteHelper`, тесты, `.gitignore`,
  `.env.example`, `application-local.properties.example`).
- Проверено: в оригинале нет `src/test` и логгеров (`org.slf4j`/`System.out`), нет
  `.gitignore`; `src/main/db_auto_helper.db` отслеживается git и содержит реальные записи
  (PII в документ не переносился). В staging секретов в исходниках и `application.properties`
  не осталось, БД из рабочего дерева удалена.
- Никакие команды git и maven не выполнялись; код оригинального проекта не изменялся.

### 8.2. Снимок состояния рефакторинга (2026-12-04 11:29 +07:00)

| Файл staging | Состояние на момент снимка |
| --- | --- |
| `src/main/resources/application.properties` | ✅ только `${ENV:default}`, секретов нет |
| `src/main/java/.../specs/Constants.java` | ✅ только DDL/лимиты, секретов нет |
| `src/main/java/.../config/{Bot,Starline,Telegram,App}Properties.java`, `AppConfig.java` | ✅ созданы |
| `src/main/java/.../util/DateTimes.java` | ✅ создан и используется сервисами |
| `src/main/java/.../exception/{Database,StarlineApi}Exception.java` | ✅ созданы |
| `src/main/java/.../service/Scheduler.java` | ✅ переписан: `@Component` + `@Scheduled`, дедупликация уведомлений, chat id из конфига |
| `src/main/java/.../service/TelegramBot.java` | ✅ переписан: роутер команд, белый список чатов, обрезка длинных сообщений, логирование |
| `src/main/java/.../service/ApiStarline.java` | ✅ переписан: `@Service`, кэш cookie, `401/403`, таймауты, MD5 через JDK |
| `src/main/java/.../specs/SQLiteHelper.java` | ✅ переписан: соединение на операцию, WAL, DDL при старте, `OptionalInt` |
| `src/main/java/.../AutoHelperBot.java`, `config/BotInitializer.java` | ✅ переписаны; `BotConfig` удалён |
| `pom.xml` | ✅ переписан: `artifactId auto-helper`, лишние зависимости удалены |
| `src/test/java/...` | ✅ 3 теста: `SQLiteHelperTest`, `DateTimesTest`, `PropertiesBindingTest` |
| `.github/workflows/ci.yml` | ✅ CI: `mvn clean verify`, проверка отсутствия секретов и закоммиченной БД |
| `src/main/db_auto_helper.db` | ✅ удалён из staging (осталось очистить историю git) |
| `.gitignore`, `.env.example`, `application-local.properties.example` | ✅ созданы |
| `README.md` | ✅ переписан (259 строк), ссылается на `docs/SECRETS.md` |
| `docs/SECRETS.md` | ✅ создан (регламент хранения/ротации секретов) |
| `docs/IMPROVEMENTS.md` | ✅ этот документ |

Рефакторинг идёт параллельно: перед приёмкой работы статусы в этой таблице нужно
перепроверить (достаточно посмотреть указанные файлы; повторный аудит не нужен).

### 8.3. Быстрая самопроверка после исправлений

```bash
# секретов в исходниках и properties нет: значения — только плейсхолдеры вида ${ENV:}
grep -rnE '(token|secret|pass|email|device)[^=]*=[[:space:]]*"[^"]{6,}"' src/main/java
grep -rnE '^[a-z.-]*(token|secret|pass|email)[a-z.-]*=[^$[:space:]].+' src/main/resources/application.properties
# независимое сканирование на утёкшие значения (если установлен gitleaks)
gitleaks detect --source . --no-git -v
# мёртвых catch/ошибок нет (комментарии-«рассказы о прошлом» исключены)
grep -rnE "catch \((SQLException|TelegramApiException|ParseException) ignored\)" src/main/java | grep -vE ':[0-9]+:[[:space:]]*(\*|//)'
# планировщик — Spring-бин, а не анонимный подкласс
grep -rn "@Scheduled\|@Component" src/main/java/com/example/autoHelperBot/service
# нет жёстких chat_id/ip в коде (только в javadoc-комментариях)
grep -rnE -- "-?[0-9]{8,}|100\.[0-9]{1,3}\." src/main/java | grep -vE ':[0-9]+:[[:space:]]*(\*|//)'
# сборка и тесты
mvn -q clean verify
```

### 8.4. Что важно не потерять при рефакторинге

- Поведение команд должно остаться прежним (`/start`, `/mileage`, `/engine`, `/trans`,
  `/errors`, `/requests`), а тексты ответов — совместимыми.
- Пороги из старой БД (`engine`/`transmission`) нельзя потерять: нужна миграция (P2-27).
- Уведомления не должны дублироваться каждый час: нужен флаг «уже уведомлён» (P0-8).
- Любая правка, затрагивающая `chat_id` уведомлений, должна сопровождаться проверкой
  в тестовом чате: сломанный chat id = молчаливое отсутствие напоминаний.

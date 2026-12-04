# auto-helper

Персональный автомобильный Telegram-бот — помощник для контроля пробега и напоминаний о замене масла.
Бот читает телематику Starline (пробег и ошибки OBD), хранит пороги замены масла в локальной базе
SQLite и раз в час проверяет, не пора ли менять масло в двигателе или в АКПП.

- Репозиторий: <https://github.com/BOCTOK22rus/auto-helper>
- Бот: `@AutoHelperQashqaiBot`
- Стек: Java 17, Spring Boot 3.4.2, Maven

## Возможности

- Чтение текущего пробега автомобиля из OBD-параметров Starline.
- Чтение текущих ошибок OBD: код, описание на русском языке и время возникновения.
- Установка «сколько километров осталось до следующей замены масла» отдельно для двигателя
  и отдельно для АКПП: порог = текущий пробег + указанный интервал.
- Периодическая (раз в час) проверка пробега и уведомление в заданный Telegram-чат,
  когда пробег дошёл до сохранённого порога: «Пора менять масло в двигателе» / «Пора менять масло в коробке».
- Логирование всех пользовательских команд в локальную базу SQLite.
- Команда для просмотра последних запросов к боту.

## Команды бота

| Команда | Что делает | Пример |
| --- | --- | --- |
| `/start` | Показывает приветствие и список доступных команд | `/start` |
| `/mileage` | Запрашивает у Starline и присылает текущий пробег в километрах | `/mileage` |
| `/engine <км>` | Фиксирует текущий пробег и устанавливает интервал до замены масла в двигателе; порог замены = текущий пробег + `<км>` | `/engine 8000` |
| `/trans <км>` | То же для АКПП: фиксирует текущий пробег и устанавливает интервал до замены масла в коробке | `/trans 6000` |
| `/errors` | Показывает текущие ошибки OBD: описание, код и время; если ошибок нет — сообщает об этом | `/errors` |
| `/requests` | Показывает 5 последних запросов из базы данных | `/requests` |
| любой другой текст | Бот отвечает «Я не знаю что такое …» и предлагает отправить команду из списка | `привет` |

Аргумент команд `/engine` и `/trans` обязателен и должен быть **положительным** целым числом;
иначе бот ответит «Ошибка: аргумент должен быть положительным целым числом километров.».

## Как это работает

Обработка команды (Telegram → TelegramBot → ApiStarline → Starline API → SQLite):

```text
Telegram (long polling)
      |
      | Update
      v
BotInitializer — регистрирует long-polling бота по событию ApplicationReadyEvent
      |
      v
TelegramBot (роутер команд) --► SQLiteHelper --► таблица requests (лог команд)
      |
      v
ApiStarline (сервис)
      |  1. getCode(appId, md5(appSecret))
      |  2. getToken(appId, md5(appSecret + code))
      |  3. user/login            -> user_token
      |  4. auth.slid             -> cookie slnet (кэшируется сервисом)
      v
Starline API (id.starline.ru, developer.starline.ru)
      |  device/{deviceId}/obd_params   — пробег
      |  device/{deviceId}/obd_errors   — ошибки OBD
      v
SQLite (engine, transmission, errors, requests, admins)
```

- `TelegramBot` разбирает текст сообщения, отделяет команду от аргумента и маршрутизирует
  её в соответствующий обработчик, попутно записывая команду в таблицу `requests`.
- `ApiStarline` при первом обращении (и после истечения кэша) проходит цепочку авторизации
  (getCode → getToken → user/login → auth.slid), получает cookie `slnet` и кэширует её на
  10 минут, чтобы не проходить авторизацию заново на каждую команду. При ответе 401/403
  cookie сбрасывается и запрос повторяется один раз.
- В запросе `user/login` **всегда** отправляется заголовок `user_ip` — Starline может
  отклонять авторизацию без него. Адрес задаётся параметром `starline.user-ip`, а если он
  пуст — определяется автоматически (`ClientIpResolver`): сначала внешний IP через
  публичный сервис, при неудаче — локальный адрес машины. Найденное значение кэшируется
  на 30 минут; в лог адрес попадает в замаскированном виде.
- Результаты запросов ошибок сохраняются в таблицу `errors`, пороги замены масла — в `engine` и `transmission`.

Планировщик уведомлений:

```text
Scheduler (@Scheduled: initialDelay, period)
      |
      +--► ApiStarline — текущий пробег
      |
      +--► SQLite — последний сохранённый порог из engine и из transmission
      |
      +--► если текущий пробег >= порога
             --> сообщение в чат telegram.notify-chat-id
```

## Технологии и структура проекта

Стек:

- Java 17, Maven
- Spring Boot 3.4.2 (`spring-boot-starter`: ядро, логирование SLF4J/Logback, планировщик Spring).
  Веб-сервер не используется: бот работает через long polling, поэтому `spring-boot-starter-web`
  в проекте отсутствует
- Telegram Bots (`org.telegram:telegrambots 6.5.0`), long polling
- `org.json` для разбора ответов Starline; MD5 для цепочки авторизации — средствами JDK
- SQLite через `org.xerial:sqlite-jdbc` (без ORM). Lombok не используется: геттеры/сеттеры
  и логирование написаны явно, поэтому сборка не зависит от версии Lombok

Структура проекта:

```text
auto-helper/
├── pom.xml                                  — Maven-сборка (Spring Boot 3.4.2, Java 17)
├── .gitignore                               — что не попадает в git (секреты, БД, target)
├── .env.example                             — шаблон переменных окружения (без реальных значений)
├── .github/workflows/ci.yml                 — CI: сборка, тесты, проверка отсутствия секретов
├── docs/
│   ├── SECRETS.md                           — как хранить, передавать и ротировать секреты
│   └── IMPROVEMENTS.md                      — предложения по улучшениям и известные ограничения
├── src/main/resources/
│   ├── application.properties               — только плейсхолдеры ${ENV:default}, без секретов
│   └── application-local.properties.example — шаблон локального профиля (сам файл в .gitignore)
└── src/main/java/com/example/autoHelperBot/
    ├── AutoHelperBot.java                   — точка входа Spring Boot, @EnableScheduling
    ├── config/
    │   ├── BotProperties.java               — свойства bot.* (@ConfigurationProperties)
    │   ├── StarlineProperties.java          — свойства starline.*
    │   ├── TelegramProperties.java          — свойства telegram.*
    │   ├── AppProperties.java               — свойства app.* (путь к БД, параметры проверки пробега)
    │   ├── BotInitializer.java              — регистрация long-polling бота по ApplicationReadyEvent
    │   └── AppConfig.java                   — бины HttpClient (таймауты) и DateTimes
    ├── exception/
    │   ├── StarlineApiException.java        — ошибки взаимодействия со Starline
    │   └── DatabaseException.java           — ошибки локальной БД
    ├── service/
    │   ├── TelegramBot.java                 — роутер команд и отправка ответов
    │   ├── ApiStarline.java                 — клиент Starline API, цепочка авторизации, кэш cookie
    │   ├── Scheduler.java                   — @Scheduled-проверка порогов и уведомления
    │   ├── ClientIpResolver.java            — значение заголовка user_ip: конфиг → автоопределение → локальный
    │   ├── PublicIpDetector.java            — определение внешнего IP через публичные сервисы
    │   └── IpDetector.java                  — интерфейс источника IP (подменяется в тестах)
    ├── specs/
    │   ├── SQLiteHelper.java                — Spring-бин: соединение на операцию, WAL, авто-создание схемы
    │   └── Constants.java                   — DDL-схема и паттерны, без секретов
    └── util/
        └── DateTimes.java                   — общий форматтер даты и времени

src/test/java/com/example/autoHelperBot/     — JUnit 5 тесты
├── config/PropertiesBindingTest.java        — имена ключей конфигурации, значения по умолчанию
├── service/ClientIpResolverTest.java         — приоритет источников user_ip, кэш, маскирование
├── specs/SQLiteHelperTest.java              — схема БД, пороги, конкурентная запись, /requests
└── util/DateTimesTest.java                  — формат даты и часовой пояс
```

## Быстрый старт

Требования:

- JDK 17
- Maven 3.8+ (или встроенный wrapper, если он есть в вашей копии репозитория)
- Аккаунт Starline с приложением в <https://developer.starline.ru> и подключённой телематикой
- Токен Telegram-бота от [@BotFather](https://t.me/BotFather) и chat id чата для уведомлений

1. Клонируйте репозиторий:

   ```bash
   git clone https://github.com/BOCTOK22rus/auto-helper.git
   cd auto-helper
   ```

2. Задайте переменные окружения (минимум — токен бота и параметры Starline).
   Список переменных и их назначение — в разделе [Конфигурационные параметры](#конфигурационные-параметры),
   шаблон — в `.env.example`. Для локального запуска удобнее второй способ:

   - переменные окружения, либо
   - файл `src/main/resources/application-local.properties` (он в `.gitignore`) вместе с
     `SPRING_PROFILES_ACTIVE=local`.

3. Соберите проект:

   ```bash
   mvn clean package
   ```

4. Запустите приложение:

   ```bash
   java -jar target/auto-helper-0.0.1-SNAPSHOT.jar
   ```

5. Запуск в IDE (IntelliJ IDEA):

   - откройте проект как Maven-проект;
   - в Run Configuration для класса `com.example.autoHelperBot.AutoHelperBot` задайте
     переменные окружения (или `SPRING_PROFILES_ACTIVE=local` при использовании `application-local.properties`);
   - запустите класс `AutoHelperBot` — бот начнёт принимать сообщения сразу после старта
     (регистрация в Telegram выполняется по событию `ApplicationReadyEvent`).

## Конфигурационные параметры

Все ключи задаются в `src/main/resources/application.properties` через плейсхолдеры вида
`${ПЕРЕМЕННАЯ:значение-по-умолчанию}`. Секреты в файле не хранятся — только ссылки на переменные окружения.

| Ключ | Переменная окружения | Значение по умолчанию | Описание |
| --- | --- | --- | --- |
| `spring.application.name` | — | `auto-helper` | Имя приложения Spring Boot |
| `bot.name` | `BOT_NAME` | `AutoHelperQashqaiBot` | Имя бота в Telegram (должно совпадать с реальным) |
| `bot.token` | `BOT_TOKEN` | пусто | Токен бота, полученный от @BotFather |
| `starline.app-id` | `STARLINE_APP_ID` | пусто | `appId` приложения, созданного в кабинете разработчика Starline |
| `starline.app-secret` | `STARLINE_APP_SECRET` | пусто | Секрет приложения Starline; используется для расчёта MD5 в цепочке авторизации |
| `starline.user-email` | `STARLINE_USER_EMAIL` | пусто | Логин (e-mail) аккаунта Starline |
| `starline.user-pass` | `STARLINE_USER_PASS` | пусто | Хеш пароля аккаунта Starline (именно его принимает API, не открытый пароль) |
| `starline.user-id` | `STARLINE_USER_ID` | пусто | ID пользователя Starline |
| `starline.device-id` | `STARLINE_DEVICE_ID` | пусто | ID устройства (телематического блока), с которого читаются OBD-параметры |
| `starline.user-ip` | `STARLINE_USER_IP` | пусто (автоопределение) | Значение заголовка `user_ip` в запросе `user/login`. Отправляется **всегда** (Starline может блокировать запросы без него): если пусто — внешний IP определяется автоматически, иначе берётся локальный адрес. Задавайте явно при работе за прокси/NAT |
| `starline.zone-id` | `STARLINE_ZONE_ID` | `Asia/Barnaul` | Часовой пояс для отображения времени ошибок OBD |
| `telegram.notify-chat-id` | `TELEGRAM_NOTIFY_CHAT_ID` | пусто | Chat id чата, в который планировщик присылает уведомления о замене масла |
| `telegram.allowed-chat-ids` | `TELEGRAM_ALLOWED_CHAT_IDS` | пусто | Список chat id, которым разрешено пользоваться ботом (ограничение доступа) |
| `app.db-path` | `APP_DB_PATH` | `data/auto_helper.db` | Путь к файлу базы данных SQLite |
| `app.mileage-check.initial-delay-ms` | `MILEAGE_CHECK_INITIAL_DELAY_MS` | `600000` | Задержка перед первым запуском проверки пробега, мс (10 минут) |
| `app.mileage-check.period-ms` | `MILEAGE_CHECK_PERIOD_MS` | `3600000` | Период проверки пробега, мс (1 час) |

## Хранение секретов

Репозиторий публичный, поэтому токенов, паролей и идентификаторов устройств в нём нет:

- в `src/main/resources/application.properties` закоммичены только плейсхолдеры `${ENV:default}`;
- локально секреты задаются в `src/main/resources/application-local.properties` (файл в `.gitignore`)
  и включаются профилем `SPRING_PROFILES_ACTIVE=local`, либо через переменные окружения;
- в CI значения берутся из зашифрованных secrets GitHub Actions;
- шаблон переменных без реальных значений — `.env.example`.

Подробный порядок работы с секретами и ротации ключей — в [docs/SECRETS.md](docs/SECRETS.md).
Никогда не коммитьте `application-local.properties`, `.env` и реальные значения в README, issues и логи.

## Схема базы данных

Хранилище — SQLite, файл по пути `app.db-path` (по умолчанию `data/auto_helper.db`).
Схема создаётся автоматически при старте (`SQLiteHelper`, режим WAL); DDL-описания таблиц хранятся
в `specs/Constants.java`.

| Таблица | Поля | Назначение |
| --- | --- | --- |
| `requests` | `user_name`, `command_bot`, `request_time` | Лог пользовательских запросов: кто, какую команду и когда отправил |
| `engine` | `oil_change_mileage`, `mileage_replacement`, `create_time` | Порог замены масла в двигателе: пробег на момент установки и порог, при достижении которого нужно менять масло |
| `transmission` | `oil_change_mileage`, `mileage_replacement`, `create_time` | То же для АКПП |
| `errors` | `code`, `description`, `timestamp`, `create_time` | Ошибки OBD: код, описание на русском, время ошибки и время записи |
| `admins` | `name`, `create_time` | Служебная таблица администраторов бота |

Дополнительно каждая таблица содержит служебный первичный ключ `id` (автоинкремент),
по которому выбираются последние записи (например, последний установленный порог).

## Планировщик

- Проверка выполняется методом `Scheduler` с аннотацией `@Scheduled` (планировщик включён через
  `@EnableScheduling` в классе `AutoHelperBot`).
- Первый запуск — через `app.mileage-check.initial-delay-ms` (по умолчанию 600000 мс = 10 минут),
  далее с периодом `app.mileage-check.period-ms` (по умолчанию 3600000 мс = 1 час).
- На каждой итерации планировщик получает текущий пробег из Starline, сравнивает его с последними
  порогами из таблиц `engine` и `transmission` и, если пробег дошёл до порога, отправляет
  уведомление в чат `telegram.notify-chat-id`.

Настройка периода — через переменные окружения:

```bash
# проверка раз в 30 минут, первый запуск через 2 минуты
MILEAGE_CHECK_PERIOD_MS=1800000
MILEAGE_CHECK_INITIAL_DELAY_MS=120000
```

## Известные ограничения

- Бот рассчитан на один автомобиль: `starline.device-id` задаётся в конфигурации один раз.
- Уведомления планировщика уходят в один чат (`telegram.notify-chat-id`), а не всем пользователям.
- Работа идёт через long polling; режим вебхуков не используется.
- При недоступности Starline или неверных учётных данных запрос завершится ошибкой — ретраев
  и очереди отложенных запросов нет.
- Доступ к боту ограничивается списком `telegram.allowed-chat-ids`; многопользовательского
  разделения данных (у каждого свой автомобиль) нет.
- База SQLite локальная: миграций и автоматического резервного копирования нет.
- Команда `/requests` показывает только 5 последних запросов.
- Пороги замены масла задаются в километрах и не учитывают время/моточасы.

Идеи развития и более подробный разбор ограничений — в [docs/IMPROVEMENTS.md](docs/IMPROVEMENTS.md).

## Лицензия и автор

Автор: [BOCTOK22rus](https://github.com/BOCTOK22rus) — проект <https://github.com/BOCTOK22rus/auto-helper>.
Лицензия в репозитории не указана; для использования кода уточните условия у автора.

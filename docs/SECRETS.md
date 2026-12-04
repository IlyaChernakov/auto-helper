# Хранение секретов в auto-helper

Документ описывает, **как в этом проекте обращаются с секретами**, почему их
нельзя хранить в репозитории и что делать, если секрет всё-таки утёк.

---

## 1. Что считается секретом

| Секрет | Где используется | Переменная окружения |
|---|---|---|
| Токен Telegram-бота | регистрация long-polling бота, отправка сообщений | `BOT_TOKEN` |
| Секрет приложения Starline | цепочка авторизации API | `STARLINE_APP_SECRET` |
| Хеш пароля Starline | авторизация пользователя | `STARLINE_USER_PASS` |
| Логин Starline | авторизация пользователя | `STARLINE_USER_EMAIL` |
| Идентификатор пользователя Starline | учётная запись | `STARLINE_USER_ID` |
| Идентификатор устройства Starline | чтение OBD конкретного авто | `STARLINE_DEVICE_ID` |
| Идентификатор приложения Starline | цепочка авторизации API | `STARLINE_APP_ID` |
| Chat ID для уведомлений | адресат напоминаний | `TELEGRAM_NOTIFY_CHAT_ID` |

Дополнительно **персональными данными** являются:

* файл базы SQLite (`data/auto_helper.db`) — в нём история запросов
  пользователей, ошибки автомобиля и «белый список» администраторов;
* локальный профиль `application-local.properties`.

Такие файлы тоже не должны попадать в git (см. `.gitignore`).

---

## 2. Главное правило

> В репозитории хранятся только **имена** переменных окружения и **пустые
> заглушки**. Значения секретов живут в окружении: локально — в
> незакоммиченном файле, в CI/CD — в зашифрованных секретах GitHub, на
> сервере — в `EnvironmentFile` systemd или в секретах оркестратора.

Файл [`src/main/resources/application.properties`](../src/main/resources/application.properties)
коммитится и содержит только ссылки на переменные окружения:

```properties
bot.token=${BOT_TOKEN:}
starline.app-secret=${STARLINE_APP_SECRET:}
```

Spring Boot подставляет значения на старте. Если переменная не задана —
получается пустая строка, и приложение **падает с понятным списком
незаполненных ключей** (`BotInitializer#validateConfiguration`), а не
запускается «полуживым».

---

## 3. Три способа задать секреты

### 3.1. Переменные окружения (основной, продакшн)

Универсально работает в Docker, systemd, Kubernetes и на любой ОС.

```bash
export BOT_TOKEN="..."
export STARLINE_APP_ID="..."
export STARLINE_APP_SECRET="..."
export STARLINE_USER_EMAIL="..."
export STARLINE_USER_PASS="..."
export STARLINE_DEVICE_ID="..."
export TELEGRAM_NOTIFY_CHAT_ID="-100..."
java -jar target/auto-helper-0.0.1-SNAPSHOT.jar
```

Полный список — в [`.env.example`](../.env.example). Локально удобно держать
его копию в `.env` (файл в `.gitignore`):

```bash
cp .env.example .env      # заполнить значения
set -a; . ./.env; set +a  # Linux/macOS: загрузить в окружение
```

### 3.2. Локальный профиль Spring (удобно в IDE)

1. Скопируйте шаблон:
   `src/main/resources/application-local.properties.example`
   → `src/main/resources/application-local.properties`
2. Впишите значения.
3. Запустите с активным профилем: `SPRING_PROFILES_ACTIVE=local`
   (или в IntelliJ IDEA: *Run/Debug Configurations → Environment variables*).

Файл `application-local.properties` перечислен в `.gitignore` и **не
коммитится**; шаблон `.example` — коммитится и содержит только заглушки.

### 3.3. GitHub Actions secrets (CI/CD)

Значения задаются в репозитории:
**Settings → Secrets and variables → Actions → New repository secret**.

В workflow они подставляются через `${{ secrets.ИМЯ }}` и **никогда** не
печатаются в лог:

```yaml
- name: Запуск деплоя
  env:
    BOT_TOKEN: ${{ secrets.BOT_TOKEN }}
    STARLINE_APP_SECRET: ${{ secrets.STARLINE_APP_SECRET }}
  run: ./deploy.sh
```

Рекомендации для этого репозитория:

* держите секреты в **Environment** (`production`), а не в Repository secrets,
  если нужны ручные подтверждения перед деплоем;
* для публикации артефактов не копируйте секреты внутрь jar/образа — передавайте
  их только как переменные окружения при запуске;
* секреты не наследуют форки: PR из форка не получит доступ к `secrets.*` —
  это ожидаемо и безопасно.

---

## 4. Настройки GitHub, которые обязательно включить

1. **Secret scanning** — *Settings → Code security → Secret scanning*.
   GitHub сам находит токены известных форматов (включая токены Telegram-ботов)
   в коде и истории.
2. **Push protection** — запрещает push, если в коммите найден секрет.
3. **Dependabot alerts** — для своевременного обновления зависимостей.
4. **Branch protection** на `main`: запрет force-push, обязательный PR.
5. Проверить, что репозиторий **не нужен публичным**. Если нужен — помните:
   всё, что когда-либо попало в историю, считается раскрытым навсегда.

Проверить историю на секреты можно локально:

```bash
# быстрый поиск по текущему дереву
git grep -nE '(AA[A-Za-z0-9_-]{30,}|app-secret|APP_SECRET|user-pass)'

# полноценный аудит истории (внешние инструменты)
gitleaks detect --source . --redact
trufflehog git file://. --only-verified
```

---

## 5. Что было нарушено в исходной версии проекта

До рефакторинга секреты лежали прямо в отслеживаемых git файлах:

| Файл | Что содержалось |
|---|---|
| `src/main/resources/application.properties` | токен Telegram-бота |
| `src/main/java/.../specs/Constants.java` | `APP_SECRET`, `USER_PASS`, `USER_EMAIL`, `USER_ID`, `DEVICE_ID` |
| `src/main/java/.../service/Scheduler.java` | токен бота прямо в URL `api.telegram.org/bot<TOKEN>/sendMessage` |
| `src/main/db_auto_helper.db` | файл БД с логами пользователей, закоммиченный в git |

Сейчас ни одного из этих значений в коде нет. Но **история git не изменилась** —
старые коммиты по-прежнему содержат секреты. Действия ниже обязательны.

---

## 6. Порядок действий: секрет попал в репозиторий

### Шаг 1. Немедленно отозвать и перевыпустить

Считать секрет скомпрометированным в момент попадания в публичный репозиторий.
Удаление файла не помогает: коммит уже мог быть склонирован или закэширован.

1. **Telegram-бот**: открыть [@BotFather](https://t.me/BotFather) →
   `/mybots` → выбрать бота → **API Token** → **Revoke current token**.
   Новый токен записать в `BOT_TOKEN`.
2. **Starline**: в личном кабинете перевыпустить секрет приложения
   (`STARLINE_APP_SECRET`). Если в репозиторий попал `STARLINE_USER_PASS`
   (хеш пароля) — **сменить пароль** аккаунта Starline: хеш может
   использоваться для входа от вашего имени.
3. Проверить активность бота: `@BotFather` → *Bot Settings*, посмотреть
   историю; при подозрении на угон — удалить webhook (`/deletewebhook`) и
   сменить настройки приватности.

### Шаг 2. Вычистить историю

Инструменты: `git filter-repo` (рекомендуется) или [BFG Repo-Cleaner](https://rtyley.github.io/bfg-repo-cleaner/).

```bash
# 0) бэкап и чистая копия
git clone --mirror https://github.com/BOCTOK22rus/auto-helper.git repo-backup.git

# 1) удалить файл из всей истории
git clone https://github.com/BOCTOK22rus/auto-helper.git clean-repo
cd clean-repo
git filter-repo --path src/main/db_auto_helper.db --invert-paths

# 2) заменить конкретные строки во всей истории (пример для токена)
cat > ../replacements.txt <<'EOF'
<СТАРОЕ_ЗНАЧЕНИЕ_ТОКЕНА>==>***REMOVED***
EOF
git filter-repo --replace-text ../replacements.txt

# 3) опубликовать переписанную историю
git remote add origin https://github.com/BOCTOK22rus/auto-helper.git
git push --force --all
git push --force --tags
```

> ⚠️ Force-push переписывает историю для всех. Обязательно предупредите
> соавторов, что им нужно заново клонировать репозиторий.
> После перезаписи GitHub может ещё какое-то время отдавать старые коммиты
> из кеша — в таких случаях помогает обращение в GitHub Support с просьбой
> удалить кеш.

### Шаг 3. Проверить и закрыть

* Включить **Secret scanning** и **Push protection** (раздел 4).
* Найти и отозвать остальные копии секрета: форки, CI-логи, локальные клоны
  у коллег, Docker-образы в registry.
* Проверить биллинг/активность: у Telegram-ботов нет платных операций, но
  утёкший токен может быть использован для рассылки спама от вашего имени
  (жалобы → блокировка бота).
* Записать инцидент в `docs/` и обновить этот документ, если регламент
  оказался неполным.

---

## 7. Чек-лист для контрибьютора

Перед каждым коммитом:

- [ ] В диффе нет токенов, паролей, приватных ключей, `chat_id`.
- [ ] `git status` не показывает `.env`, `application-local.properties`,
      `*.db`, `data/` (они в `.gitignore`).
- [ ] Новые параметры добавлены в `application.properties` **с плейсхолдером**
      `${ENV_VAR:default}` и одновременно в `.env.example`.
- [ ] Новый секрет описан в таблице раздела 1 этого документа.
- [ ] `mvn -B clean verify` проходит локально.

Полезная привычка — включить в IDE проверку на секреты (IntelliJ: *Settings →
Editor → Inspections → Security*).

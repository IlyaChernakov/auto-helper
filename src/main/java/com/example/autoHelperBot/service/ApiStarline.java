package com.example.autoHelperBot.service;

import com.example.autoHelperBot.config.StarlineProperties;
import com.example.autoHelperBot.exception.StarlineApiException;
import com.example.autoHelperBot.specs.SQLiteHelper;
import com.example.autoHelperBot.util.DateTimes;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Клиент API телематики Starline (пробег и ошибки OBD).
 */
@Service
public class ApiStarline {

    private static final Logger log = LoggerFactory.getLogger(ApiStarline.class);

    /** Базовый URL сервиса авторизации Starline. */
    private static final String ID_API_BASE = "https://id.starline.ru/apiV3";
    /** Базовый URL сервиса телематики (требует cookie slnet). */
    private static final String DEVELOPER_API_BASE = "https://developer.starline.ru/json/v1";
    /** Эндпоинт обмена slid-токена на cookie сессии. */
    private static final String AUTH_SLID_URL = "https://developer.starline.ru/json/v2/auth.slid";

    /** Имя cookie, в которой Starline хранит сессию. */
    private static final String COOKIE_NAME = "slnet";

    /**
     * Время жизни кэша cookie. Небольшой запас относительно реального TTL.
     */
    private static final long COOKIE_TTL_MINUTES = 10;

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);

    private final StarlineProperties properties;
    private final SQLiteHelper dbHelper;
    private final DateTimes dateTimes;
    private final HttpClient httpClient;

    /** Замок, чтобы несколько потоков не выполняли авторизацию одновременно. */
    private final Object authLock = new Object();

    private volatile String cachedCookie;
    private volatile Instant cookieObtainedAt = Instant.EPOCH;

    public ApiStarline(StarlineProperties properties,
                       SQLiteHelper dbHelper,
                       DateTimes dateTimes,
                       HttpClient httpClient) {
        this.properties = properties;
        this.dbHelper = dbHelper;
        this.dateTimes = dateTimes;
        this.httpClient = httpClient;
    }

    // -----------------------------------------------------------------------
    //  Публичное API
    // -----------------------------------------------------------------------

    /**
     * Возвращает текущий пробег автомобиля.
     *
     * @return пробег в километрах
     * @throws StarlineApiException если Starline недоступен или ответ не разобрался
     */
    public int getMileage() {
        JSONObject response = fetchDeviceJson("/obd_params", "obd_params");
        try {
            int mileage = response.getJSONObject("obd_params")
                    .getJSONObject("mileage")
                    .getInt("val");
            log.debug("Получен пробег: {} км", mileage);
            return mileage;
        } catch (JSONException e) {
            throw new StarlineApiException("Некорректный ответ Starline: нет поля obd_params.mileage.val", e);
        }
    }

    /**
     * Возвращает список текущих ошибок OBD и сохраняет их в локальную БД.
     *
     * @return список ошибок; пустой список, если ошибок нет
     */
    public List<ObdError> getErrors() {
        JSONObject response = fetchDeviceJson("/obd_errors", "obd_errors");
        JSONArray array = response.optJSONArray("obd_errors");
        if (array == null || array.length() == 0) {
            return List.of();
        }

        List<ObdError> errors = new ArrayList<>(array.length());
        String receivedAt = dateTimes.now();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);
            String code = item.optString("error", "?");
            String description = extractDescription(item);
            // error_ts — Unix-timestamp в секундах, приходит от автомобиля.
            long errorTimestamp = item.optLong("error_ts", 0L);
            String formattedTime = errorTimestamp > 0
                    ? dateTimes.fromEpochSecond(errorTimestamp)
                    : "время неизвестно";

            errors.add(new ObdError(code, description, formattedTime));
            dbHelper.insertError(code, description, formattedTime, receivedAt);
        }
        log.info("Получено ошибок OBD: {}", errors.size());
        return errors;
    }

    // -----------------------------------------------------------------------
    //  Авторизация и кэш cookie
    // -----------------------------------------------------------------------

    /**
     * Возвращает cookie сессии Starline, при необходимости обновляя её.
     *
     * @return значение cookie {@code slnet}
     */
    private String getCookie() {
        String cookie = cachedCookie;
        if (cookie != null && Instant.now().isBefore(cookieObtainedAt.plus(Duration.ofMinutes(COOKIE_TTL_MINUTES)))) {
            return cookie;
        }
        synchronized (authLock) {
            String current = cachedCookie;
            if (current != null && Instant.now().isBefore(cookieObtainedAt.plus(Duration.ofMinutes(COOKIE_TTL_MINUTES)))) {
                return current;
            }
            log.debug("Авторизация в Starline: получаем новую cookie {}", COOKIE_NAME);
            String freshCookie = authenticate();
            cachedCookie = freshCookie;
            cookieObtainedAt = Instant.now();
            return freshCookie;
        }
    }

    /**
     * Сбрасывает кэш cookie — вызывается при получении 401/403.
     */
    private void invalidateCookie() {
        synchronized (authLock) {
            cachedCookie = null;
            cookieObtainedAt = Instant.EPOCH;
        }
        log.debug("Cookie Starline сброшена — потребуется повторная авторизация");
    }

    /**
     * Полный цикл авторизации Starline.
     *
     * @return значение cookie {@code slnet}
     */
    private String authenticate() {
        String appSecret = properties.appSecret();
        String code = getCode(properties.appId(), md5Hex(appSecret));
        String token = getToken(properties.appId(), md5Hex(appSecret + code));
        String slidToken = userLogin(token, properties.userEmail(), properties.userPass());
        return authSlid(slidToken);
    }

    /**
     * Шаг 1: получает одноразовый code приложения.
     *
     * @param appId     идентификатор приложения
     * @param md5Secret MD5-хеш секрета приложения
     * @return code приложения
     */
    private String getCode(String appId, String md5Secret) {
        URI uri = URI.create(ID_API_BASE + "/application/getCode?appId="
                + urlEncode(appId) + "&secret=" + urlEncode(md5Secret));
        JSONObject json = parseJson(executeForBody(get(uri, null), "getCode"), "getCode");
        try {
            return json.getJSONObject("desc").getString("code");
        } catch (JSONException e) {
            throw new StarlineApiException("Starline API getCode: в ответе нет desc.code", e);
        }
    }

    /**
     * Шаг 2: обменивает code на токен приложения.
     *
     * @param appId   идентификатор приложения
     * @param appCode MD5-хеш строки {@code appSecret + code}
     * @return токен приложения
     */
    private String getToken(String appId, String appCode) {
        URI uri = URI.create(ID_API_BASE + "/application/getToken?appId="
                + urlEncode(appId) + "&secret=" + urlEncode(appCode));
        JSONObject json = parseJson(executeForBody(get(uri, null), "getToken"), "getToken");
        try {
            return json.getJSONObject("desc").getString("token");
        } catch (JSONException e) {
            throw new StarlineApiException("Starline API getToken: в ответе нет desc.token", e);
        }
    }

    /**
     * Шаг 3: авторизует пользователя и получает slid-токен.
     *
     * @param token токен приложения
     * @param email логин пользователя
     * @param pass  хеш пароля пользователя
     * @return slid-токен
     */
    private String userLogin(String token, String email, String pass) {
        String formBody = "login=" + urlEncode(email) + "&pass=" + urlEncode(pass);

        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(ID_API_BASE + "/user/login"))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("token", token)
                .POST(HttpRequest.BodyPublishers.ofString(formBody, StandardCharsets.UTF_8));
        // Заголовок user_ip необязателен: отправляем только если он задан в конфиге
        // (раньше IP был зашит в код константой).
        if (!properties.userIp().isEmpty()) {
            builder.header("user_ip", properties.userIp());
        }

        JSONObject json = parseJson(executeForBody(builder.build(), "user/login"), "user/login");
        try {
            return json.getJSONObject("desc").getString("user_token");
        } catch (JSONException e) {
            throw new StarlineApiException("Starline API user/login: в ответе нет desc.user_token", e);
        }
    }

    /**
     * Шаг 4: обменивает slid-токен на cookie сессии.
     *
     * @param slidToken slid-токен из шага 3
     * @return значение cookie {@code slnet}
     */
    private String authSlid(String slidToken) {
        JSONObject body = new JSONObject().put("slid_token", slidToken);

        HttpRequest request = HttpRequest.newBuilder(URI.create(AUTH_SLID_URL))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = execute(request, "auth.slid");
        if (response.statusCode() != 200) {
            throw new StarlineApiException("Starline API auth.slid: HTTP " + response.statusCode());
        }
        for (String setCookie : response.headers().allValues("Set-Cookie")) {
            if (setCookie.startsWith(COOKIE_NAME + "=")) {
                // Формат: "slnet=ЗНАЧЕНИЕ; Path=/; ..." — берём только значение.
                String pair = setCookie.split(";", 2)[0];
                return pair.substring(COOKIE_NAME.length() + 1);
            }
        }
        throw new StarlineApiException("Starline API auth.slid: в ответе нет cookie " + COOKIE_NAME);
    }

    // -----------------------------------------------------------------------
    //  Запросы к API устройства
    // -----------------------------------------------------------------------

    /**
     * Запрашивает данные устройства и разбирает JSON.
     *
     * <p>При 401/403 (истекла сессия) cookie сбрасывается и запрос повторяется
     * один раз — пользователю не нужно повторять команду.
     *
     * @param path      путь относительно {@code /device/{deviceId}}, например {@code /obd_params}
     * @param operation имя операции для сообщений об ошибках
     * @return разобранный JSON-ответ
     */
    private JSONObject fetchDeviceJson(String path, String operation) {
        URI uri = URI.create(DEVELOPER_API_BASE + "/device/" + urlEncode(properties.deviceId()) + path);

        for (int attempt = 1; attempt <= 2; attempt++) {
            HttpResponse<String> response = execute(get(uri, getCookie()), operation);

            if (response.statusCode() == 401 || response.statusCode() == 403) {
                log.warn("Starline {} вернул HTTP {} — обновляем сессию (попытка {})",
                        operation, response.statusCode(), attempt);
                invalidateCookie();
                continue;
            }
            if (response.statusCode() != 200) {
                throw new StarlineApiException("Starline API " + operation
                        + ": HTTP " + response.statusCode());
            }
            return parseJson(response.body(), operation);
        }
        throw new StarlineApiException("Starline API " + operation
                + ": не удалось авторизоваться после обновления сессии");
    }

    // -----------------------------------------------------------------------
    //  Низкоуровневые HTTP-помощники
    // -----------------------------------------------------------------------

    /**
     * Собирает GET-запрос к API Starline.
     *
     * @param uri    адрес
     * @param cookie значение cookie {@code slnet} либо {@code null} (для API авторизации)
     * @return готовый запрос
     */
    private HttpRequest get(URI uri, String cookie) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .GET();
        if (cookie != null) {
            builder.header("Cookie", COOKIE_NAME + "=" + cookie);
        }
        return builder.build();
    }

    /**
     * Выполняет запрос и возвращает тело ответа, требуя успешный HTTP-статус.
     *
     * <p>Используется для методов авторизации: любой ответ кроме 200 для них —
     * ошибка (в отличие от запросов к устройству, где 401 обрабатывается
     * повторной авторизацией).
     *
     * @param request   запрос
     * @param operation имя операции для сообщений об ошибках
     * @return тело ответа
     */
    private String executeForBody(HttpRequest request, String operation) {
        HttpResponse<String> response = execute(request, operation);
        if (response.statusCode() != 200) {
            throw new StarlineApiException("Starline API " + operation
                    + ": HTTP " + response.statusCode());
        }
        return response.body();
    }

    /**
     * Выполняет HTTP-запрос и превращает транспортные ошибки в доменные.
     *
     * @param request   запрос
     * @param operation имя операции для сообщений об ошибках
     * @return ответ с телом в UTF-8
     */
    private HttpResponse<String> execute(HttpRequest request, String operation) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new StarlineApiException("Starline API " + operation + ": сетевая ошибка", e);
        } catch (InterruptedException e) {
            // Восстанавливаем флаг прерывания — иначе пул потоков потеряет сигнал.
            Thread.currentThread().interrupt();
            throw new StarlineApiException("Starline API " + operation + ": запрос прерван", e);
        }
    }

    /**
     * Разбирает тело ответа как JSON.
     *
     * @param body      тело ответа
     * @param operation имя операции
     * @return JSON-объект
     */
    private JSONObject parseJson(String body, String operation) {
        try {
            return new JSONObject(body);
        } catch (JSONException e) {
            throw new StarlineApiException("Starline API " + operation + ": ответ не является JSON", e);
        }
    }

    /**
     * Достаёт русское описание ошибки OBD.
     *
     * <p>Starline может не содержать перевод для конкретного кода, поэтому
     * поведение защищено от {@code null}.
     *
     * @param item объект ошибки из ответа API
     * @return описание ошибки
     */
    private static String extractDescription(JSONObject item) {
        JSONObject descriptions = item.optJSONObject("descriptions");
        if (descriptions == null) {
            return "описание отсутствует";
        }
        String russian = descriptions.optString("ru", "");
        if (!russian.isEmpty()) {
            return russian;
        }
        return descriptions.optString("en", "описание отсутствует");
    }

    /**
     * URL-кодирование параметра запроса.
     *
     * @param value исходное значение
     * @return закодированное значение
     */
    private static String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /**
     * Считает MD5-хеш в hex-представлении.
     *
     * <p>Starline требует именно MD5 от секрета/пароля. Реализовано средствами
     * JDK, чтобы не зависеть от {@code commons-codec} (см. javadoc класса).
     *
     * @param text исходная строка
     * @return 32 символа hex в нижнем регистре
     */
    private static String md5Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                // Ручное кодирование полубайтов: String.format("%02x", b)
                // для отрицательных байт даёт неверный результат.
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            // MD5 обязателен по спецификации JVM — сюда попасть невозможно.
            throw new IllegalStateException("MD5 недоступен в текущей JVM", e);
        }
    }

    /**
     * Ошибка OBD, подготовленная для показа пользователю.
     *
     * @param code          код ошибки
     * @param description   описание ошибки
     * @param formattedTime отформатированное время возникновения
     */
    public record ObdError(String code, String description, String formattedTime) {
    }
}

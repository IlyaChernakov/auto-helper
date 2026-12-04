package com.example.autoHelperBot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Настройки доступа к телематике Starline (префикс {@code starline.*}).
 *
 * <p><b>Почему отдельный класс.</b> Раньше эти значения были публичными
 * {@code static final} константами в {@code specs.Constants} — то есть
 * зашиты в байткод и попадали в git. Теперь они приходят только из
 * внешней конфигурации и в исходниках не хранятся.
 *
 * <p>Поле {@code userPass} — это хеш пароля Starline, который API принимает
 * как «pass», а не открытый пароль пользователя.
 *
 * @param appId      идентификатор приложения Starline
 * @param appSecret  секрет приложения Starline
 * @param userEmail  логин пользователя Starline
 * @param userPass   хеш пароля пользователя Starline
 * @param userId     идентификатор пользователя Starline
 * @param deviceId   идентификатор устройства (автомобиля) для чтения OBD
 * @param userIp     необязательный заголовок {@code user_ip} при авторизации
 * @param zoneId     часовой пояс отображения времени, например {@code Asia/Barnaul}
 */
@ConfigurationProperties(prefix = "starline")
public record StarlineProperties(
        String appId,
        String appSecret,
        String userEmail,
        String userPass,
        String userId,
        String deviceId,
        String userIp,
        String zoneId
) {

    /** Значение часового пояса по умолчанию — как было зашито в старом коде. */
    private static final String DEFAULT_ZONE = "Asia/Barnaul";

    public StarlineProperties {
        appId = trim(appId);
        appSecret = trim(appSecret);
        userEmail = trim(userEmail);
        userPass = trim(userPass);
        userId = trim(userId);
        deviceId = trim(deviceId);
        userIp = trim(userIp);
        zoneId = zoneId == null || zoneId.isBlank() ? DEFAULT_ZONE : zoneId.trim();
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    /**
     * Проверяет, что задан минимально необходимый набор параметров.
     *
     * <p>Метод используется при старте приложения: лучше упасть сразу с
     * понятным списком незаполненных ключей, чем получить {@code null}
     * в середине обработки команды.
     *
     * @return список имён незаполненных параметров (пустой, если всё в порядке)
     */
    public java.util.List<String> missingRequired() {
        java.util.List<String> missing = new java.util.ArrayList<>();
        if (appId.isEmpty()) missing.add("starline.app-id (STARLINE_APP_ID)");
        if (appSecret.isEmpty()) missing.add("starline.app-secret (STARLINE_APP_SECRET)");
        if (userEmail.isEmpty()) missing.add("starline.user-email (STARLINE_USER_EMAIL)");
        if (userPass.isEmpty()) missing.add("starline.user-pass (STARLINE_USER_PASS)");
        if (deviceId.isEmpty()) missing.add("starline.device-id (STARLINE_DEVICE_ID)");
        return missing;
    }
}

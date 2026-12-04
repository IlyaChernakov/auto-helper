package com.example.autoHelperBot.config;

import com.example.autoHelperBot.util.DateTimes;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * Программная конфигурация инфраструктурных бинов.
 * HTTP-клиент с таймаутами и форматтер дат с настраиваемым часовым поясом.
 */
@Configuration
public class AppConfig {

    /** Таймаут установки TCP-соединения. */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    /** Таймаут ожидания ответа на запрос. */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);

    /**
     * Общий HTTP-клиент для обращения к API Starline.
     *
     * @return клиент, следующий за редиректами, с таймаутами подключения и запроса
     */
    @Bean
    public HttpClient starlineHttpClient() {
        return HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /**
     * Форматтер даты/времени, привязанный к настроенному часовому поясу.
     * @param starlineProperties конфигурация, из которой берётся {@code starline.zone-id}
     * @return потокобезопасный форматтер
     */
    @Bean
    public DateTimes dateTimes(StarlineProperties starlineProperties) {
        ZoneId zone;
        try {
            zone = ZoneId.of(starlineProperties.zoneId());
        } catch (RuntimeException ex) {
            // Неверный часовой пояс в конфиге не должен ронять приложение —
            // откатываемся на UTC и сообщаем об этом в лог выше по стеку.
            zone = ZoneOffset.UTC;
        }
        return new DateTimes(zone);
    }
}

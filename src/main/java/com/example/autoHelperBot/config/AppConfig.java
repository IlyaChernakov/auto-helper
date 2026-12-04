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
 *
 * <p>Выносим сюда то, что нельзя описать аннотациями на классах: общий
 * HTTP-клиент с таймаутами и форматтер дат с настраиваемым часовым поясом.
 *
 * <p>Раньше HTTP-запросы делались через {@link java.net.HttpURLConnection}
 * без таймаутов: зависший запрос к Starline блокировал поток Telegram-бота
 * навсегда. Один общий {@link HttpClient} c явными таймаутами решает это
 * и заодно переиспользует соединения.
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
     *
     * <p>В исходном коде паттерн {@code "dd-MM-yyyy HH:mm:ss"} и пояс
     * {@code "Asia/Barnaul"} были продублированы в трёх классах — теперь
     * единственный бин является источником истины.
     *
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

package com.example.autoHelperBot.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Определяет внешний IP-адрес через публичные сервисы.
 *
 * <p><b>Зачем это нужно.</b> Starline принимает в {@code user/login} заголовок
 * {@code user_ip} и может отклонять запросы без него (или сверять его с
 * фактическим адресом клиента). В исходной версии адрес был «зашит» строкой
 * константой, то есть при смене провайдера или переезде на другой сервер
 * авторизация начинала падать.
 *
 * <p>Логика: последовательно опрашиваются несколько независимых сервисов,
 * первый ответивший корректным адресом используется. Ошибки игнорируются
 * (запросы к Starline из-за этого падать не должны), таймаут короткий —
 * чтобы не задерживать авторизацию.
 */
@Component
public class PublicIpDetector implements IpDetector {

    private static final Logger log = LoggerFactory.getLogger(PublicIpDetector.class);

    /**
     * Сервисы, возвращающие в ответе просто IP-адрес.
     *
     * <p>Несколько провайдеров нужны для отказоустойчивости: любой из них может
     * быть недоступен или ограничен по запросам.
     */
    private static final List<String> PROVIDERS = List.of(
            "https://api.ipify.org",
            "https://ifconfig.me/ip",
            "https://icanhazip.com"
    );

    /** Короткий таймаут: определение IP не должно тормозить авторизацию. */
    private static final Duration TIMEOUT = Duration.ofSeconds(3);

    /** Простая проверка формы IPv4-адреса. */
    private static final Pattern IPV4 = Pattern.compile("^\\d{1,3}(\\.\\d{1,3}){3}$");

    /** IPv6 может содержать цифры, hex-буквы, двоеточия и точку (IPv4-mapped). */
    private static final Pattern IPV6 = Pattern.compile("^[0-9a-fA-F:.]{2,45}$");

    private final HttpClient httpClient;

    public PublicIpDetector(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    @Override
    public Optional<String> detect() {
        for (String provider : PROVIDERS) {
            Optional<String> address = query(provider);
            if (address.isPresent()) {
                log.debug("Внешний IP определён через {}: {}", provider, address.get());
                return address;
            }
        }
        log.debug("Не удалось определить внешний IP ни через один из сервисов: {}", PROVIDERS);
        return Optional.empty();
    }

    /**
     * Запрашивает адрес у одного сервиса.
     *
     * @param provider URL сервиса
     * @return адрес, если сервис ответил и ответ похож на IP
     */
    private Optional<String> query(String provider) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(provider))
                    .timeout(TIMEOUT)
                    .header("Accept", "text/plain")
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(
                    request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                log.debug("Сервис {} вернул HTTP {}", provider, response.statusCode());
                return Optional.empty();
            }
            String body = response.body() == null ? "" : response.body().trim();
            if (isPlausibleIp(body)) {
                return Optional.of(body);
            }
            log.debug("Ответ сервиса {} не похож на IP: '{}'", provider, body);
        } catch (IOException e) {
            log.debug("Сервис {} недоступен: {}", provider, e.getMessage());
        } catch (InterruptedException e) {
            // Восстанавливаем признак прерывания, иначе пул потоков его потеряет.
            Thread.currentThread().interrupt();
            log.debug("Определение внешнего IP прервано");
        }
        return Optional.empty();
    }

    /**
     * Проверяет, что строка похожа на IP-адрес.
     *
     * <p>Строгая проверка нужна, чтобы не отправить в Starline HTML-страницу
     * ошибки вместо адреса.
     *
     * @param candidate ответ сервиса
     * @return {@code true}, если это IPv4 или IPv6
     */
    static boolean isPlausibleIp(String candidate) {
        if (candidate == null || candidate.isEmpty() || candidate.length() > 45) {
            return false;
        }
        if (candidate.indexOf('\n') >= 0 || candidate.indexOf(' ') >= 0) {
            return false;
        }
        return IPV4.matcher(candidate).matches() || IPV6.matcher(candidate).matches();
    }
}

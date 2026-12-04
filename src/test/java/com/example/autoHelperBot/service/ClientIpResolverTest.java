package com.example.autoHelperBot.service;

import com.example.autoHelperBot.config.StarlineProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Тесты выбора значения для заголовка {@code user_ip}.
 *
 * <p>Проверяют приоритет источников и то, что метод {@code resolve()} никогда
 * не возвращает пустое значение — иначе Starline может отклонить авторизацию.
 *
 * <p>Реальная сеть не используется: {@link IpDetector} подменяется лямбдой.
 */
class ClientIpResolverTest {

    /**
     * Собирает конфигурацию Starline с нужным {@code user-ip}.
     *
     * @param userIp значение из конфигурации (пусто — автоопределение)
     * @return конфигурация
     */
    private static StarlineProperties properties(String userIp) {
        return new StarlineProperties(
                "app-id", "app-secret", "user@example.com", "pass-hash",
                "42", "device-1", userIp, "Asia/Barnaul");
    }

    @Test
    @DisplayName("Явно заданный starline.user-ip имеет приоритет над автоопределением")
    void configuredValueWins() {
        AtomicInteger detectorCalls = new AtomicInteger();
        ClientIpResolver resolver = new ClientIpResolver(properties("10.11.12.13"), () -> {
            detectorCalls.incrementAndGet();
            return Optional.of("203.0.113.7");
        });

        assertThat(resolver.resolve()).isEqualTo("10.11.12.13");
        // Автоопределение не должно даже запускаться.
        assertThat(detectorCalls).hasValue(0);
    }

    @Test
    @DisplayName("При пустом конфиге используется автоопределённый адрес")
    void fallsBackToDetectedAddress() {
        ClientIpResolver resolver = new ClientIpResolver(properties(""), () -> Optional.of("203.0.113.7"));

        assertThat(resolver.resolve()).isEqualTo("203.0.113.7");
    }

    @Test
    @DisplayName("Автоопределённый адрес кэшируется, а не запрашивается на каждый вызов")
    void cachesDetectedAddress() {
        AtomicInteger detectorCalls = new AtomicInteger();
        ClientIpResolver resolver = new ClientIpResolver(properties(""), () -> {
            detectorCalls.incrementAndGet();
            return Optional.of("203.0.113.7");
        });

        resolver.resolve();
        resolver.resolve();
        resolver.resolve();

        assertThat(detectorCalls).hasValue(1);
    }

    @Test
    @DisplayName("Если внешний адрес определить не удалось, возвращается локальный")
    void fallsBackToLocalAddressWhenDetectionFails() {
        ClientIpResolver resolver = new ClientIpResolver(properties(""), Optional::empty);

        String resolved = resolver.resolve();

        assertThat(resolved).isNotBlank();
        assertThat(resolved).matches("^(\\d{1,3}\\.){3}\\d{1,3}$");
    }

    @Test
    @DisplayName("Адрес маскируется для логов")
    void masksAddressInLogs() {
        assertThat(ClientIpResolver.mask("203.0.113.7")).isEqualTo("203.0.113.***");
        assertThat(ClientIpResolver.mask("2001:db8::1")).isEqualTo("2001:db8::***");
        assertThat(ClientIpResolver.mask("")).isEmpty();
        assertThat(ClientIpResolver.mask(null)).isEmpty();
    }

    @Test
    @DisplayName("Ответ сервиса принимается только если он похож на IP")
    void validatesDetectedAddress() {
        assertThat(PublicIpDetector.isPlausibleIp("203.0.113.7")).isTrue();
        assertThat(PublicIpDetector.isPlausibleIp("2001:db8::1")).isTrue();
        assertThat(PublicIpDetector.isPlausibleIp("<html>error</html>")).isFalse();
        assertThat(PublicIpDetector.isPlausibleIp("two words")).isFalse();
        assertThat(PublicIpDetector.isPlausibleIp("")).isFalse();
        assertThat(PublicIpDetector.isPlausibleIp(null)).isFalse();
    }
}

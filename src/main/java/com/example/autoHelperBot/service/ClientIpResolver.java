package com.example.autoHelperBot.service;

import com.example.autoHelperBot.config.StarlineProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.time.Duration;
import java.time.Instant;
import java.util.Enumeration;

/**
 * Определяет значение заголовка {@code user_ip} для запроса авторизации Starline.
 */
@Component
public class ClientIpResolver {

    private static final Logger log = LoggerFactory.getLogger(ClientIpResolver.class);

    /** Время жизни кэша автоопределённого адреса. */
    private static final long CACHE_TTL_MINUTES = 30;

    /** Значение-крайний случай, если вообще ничего определить не удалось. */
    private static final String LOOPBACK = "127.0.0.1";

    private final StarlineProperties properties;
    private final IpDetector ipDetector;

    /** Кэш автоопределённого адреса (только для случая, когда конфиг пуст). */
    private volatile String cachedIp;
    private volatile Instant cachedAt = Instant.EPOCH;

    public ClientIpResolver(StarlineProperties properties, IpDetector ipDetector) {
        this.properties = properties;
        this.ipDetector = ipDetector;
    }

    /**
     * Возвращает адрес для заголовка {@code user_ip}.
     *
     * @return непустая строка с IP-адресом
     */
    public String resolve() {
        // 1. Явно заданное значение всегда в приоритете (прокси, NAT, статический IP).
        String configured = properties.userIp();
        if (!configured.isEmpty()) {
            return configured;
        }

        // 2. Кэш автоопределения.
        String cached = cachedIp;
        if (cached != null && Instant.now().isBefore(cachedAt.plus(Duration.ofMinutes(CACHE_TTL_MINUTES)))) {
            return cached;
        }

        synchronized (this) {
            String current = cachedIp;
            if (current != null && Instant.now().isBefore(cachedAt.plus(Duration.ofMinutes(CACHE_TTL_MINUTES)))) {
                return current;
            }
            String resolved = ipDetector.detect().orElseGet(ClientIpResolver::localAddress);
            cachedIp = resolved;
            cachedAt = Instant.now();
            log.info("starline.user-ip не задан — автоматически определён адрес {} "
                    + "(кэш на {} мин)", mask(resolved), CACHE_TTL_MINUTES);
            return resolved;
        }
    }

    /**
     * Находит локальный не-loopback IPv4-адрес машины.
     *
     * @return адрес либо {@value #LOOPBACK}, если подходящего нет
     */
    static String localAddress() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface networkInterface = interfaces.nextElement();
                if (!networkInterface.isUp() || networkInterface.isLoopback()) {
                    continue;
                }
                Enumeration<InetAddress> addresses = networkInterface.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (address instanceof Inet4Address && !address.isLoopbackAddress()) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (SocketException e) {
            log.debug("Не удалось перечислить сетевые интерфейсы: {}", e.getMessage());
        }
        return LOOPBACK;
    }

    /**
     * Маскирует последний октет IPv4 для логов.
     *
     * @param ip адрес
     * @return адрес с замаскированной последней частью
     */
    static String mask(String ip) {
        if (ip == null || ip.isEmpty()) {
            return "";
        }
        int lastDot = ip.lastIndexOf('.');
        if (lastDot > 0) {
            return ip.substring(0, lastDot) + ".***";
        }
        int lastColon = ip.lastIndexOf(':');
        if (lastColon > 0) {
            return ip.substring(0, lastColon) + ":***";
        }
        return "***";
    }
}

package com.example.autoHelperBot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Точка входа приложения auto-helper.
 *
 * <p><b>Что изменилось:</b> раньше здесь создавался планировщик
 * ({@code new Scheduler() { }}) и запускался вручную вне Spring-контекста —
 * причём с нулевой задержкой, до готовности приложения. Теперь расписанием
 * управляет Spring:
 * <ul>
 *   <li>{@link EnableScheduling} включает обработку {@code @Scheduled};</li>
 *   <li>{@link ConfigurationPropertiesScan} регистрирует типизированные
 *       конфигурации ({@code BotProperties}, {@code StarlineProperties},
 *       {@code TelegramProperties}, {@code AppProperties});</li>
 *   <li>сам метод {@code main} содержит только запуск приложения.</li>
 * </ul>
 */
@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class AutoHelperBot {

    public static void main(String[] args) {
        SpringApplication.run(AutoHelperBot.class, args);
    }
}

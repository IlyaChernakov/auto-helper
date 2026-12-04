package com.example.autoHelperBot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Точка входа приложения auto-helper.
 */
@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class AutoHelperBot {

    public static void main(String[] args) {
        SpringApplication.run(AutoHelperBot.class, args);
    }
}

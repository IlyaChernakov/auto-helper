package com.example.autoHelperBot.service;

import java.util.Optional;

/**
 * Источник внешнего («белого») IP-адреса, под которым машина видна в интернете.
 */
@FunctionalInterface
public interface IpDetector {

    /**
     * Определяет внешний IP-адрес.
     *
     * @return адрес либо {@link Optional#empty()}, если определить не удалось
     */
    Optional<String> detect();
}

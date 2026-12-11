package com.erp.emulator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Эмулятор внешней учётной системы (ERP): отдаёт отгрузки и оплаты по REST. */
@SpringBootApplication
public class ErpEmulatorApplication {

    public static void main(String[] args) {
        SpringApplication.run(ErpEmulatorApplication.class, args);
    }

}

package com.profitability.config;

import com.profitability.domain.Role;
import com.profitability.domain.User;
import com.profitability.domain.enums.RoleCode;
import com.profitability.repository.RoleRepository;
import com.profitability.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * При первом запуске (таблица users пуста) создаёт стартовых пользователей.
 * Пароли по умолчанию - только для разработки и демонстрации: сразу смените их.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements ApplicationRunner {

    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder encoder;

    @Value("${app.admin.login:admin}")
    private String adminLogin;
    @Value("${app.admin.password:Admin123!}")
    private String adminPassword;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (users.count() > 0) {
            return;
        }
        create(adminLogin, adminPassword, "Администратор системы", RoleCode.ADMIN);
        create("analyst", "Analyst123!", "Финансовый аналитик", RoleCode.ANALYST);
        create("sales", "Sales123!", "Менеджер по продажам", RoleCode.SALES);
        log.warn("Созданы стартовые пользователи (admin / analyst / sales). Смените пароли!");
    }

    private void create(String login, String password, String fullName, RoleCode code) {
        Role role = roles.findByCode(code).orElseThrow(() ->
                new IllegalStateException("В БД нет роли " + code + ": выполните schema.sql"));
        User u = new User();
        u.setLogin(login);
        u.setPasswordHash(encoder.encode(password));
        u.setFullName(fullName);
        u.setRole(role);
        u.setActive(true);
        users.save(u);
    }
}

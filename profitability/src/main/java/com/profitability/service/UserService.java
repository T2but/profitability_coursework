package com.profitability.service;

import com.profitability.domain.Role;
import com.profitability.domain.User;
import com.profitability.domain.enums.RoleCode;
import com.profitability.exception.BusinessRuleException;
import com.profitability.exception.NotFoundException;
import com.profitability.repository.RoleRepository;
import com.profitability.repository.UserRepository;
import com.profitability.security.CurrentUser;
import com.profitability.web.dto.CreateUserRequest;
import com.profitability.web.dto.UpdateUserRequest;
import com.profitability.web.dto.UserDto;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder encoder;
    private final CurrentUser currentUser;

    @Transactional(readOnly = true)
    public List<UserDto> list(RoleCode role) {
        List<User> found = role == null ? users.findAll() : users.findByRole_Code(role);
        return found.stream().map(UserService::toDto).toList();
    }

    @Transactional
    public UserDto create(CreateUserRequest r) {
        String login = r.login().trim();
        if (users.existsByLogin(login)) {
            throw new BusinessRuleException("Пользователь с логином «" + login + "» уже существует");
        }
        User u = new User();
        u.setLogin(login);
        u.setPasswordHash(encoder.encode(r.password()));
        u.setFullName(r.fullName().trim());
        u.setRole(findRole(r.role()));
        u.setActive(true);
        return toDto(users.save(u));
    }

    @Transactional
    public UserDto update(Long id, UpdateUserRequest r) {
        User u = users.findById(id).orElseThrow(() -> new NotFoundException("Пользователь не найден: " + id));
        boolean self = id.equals(currentUser.id());
        if (self && (!r.active() || r.role() != u.getRole().getCode())) {
            throw new BusinessRuleException("Нельзя отключить себя или сменить собственную роль");
        }
        u.setFullName(r.fullName().trim());
        u.setRole(findRole(r.role()));
        u.setActive(r.active());
        if (r.newPassword() != null && !r.newPassword().isBlank()) {
            u.setPasswordHash(encoder.encode(r.newPassword()));
        }
        return toDto(users.save(u));
    }

    private Role findRole(RoleCode code) {
        return roles.findByCode(code)
                .orElseThrow(() -> new NotFoundException("Роль не найдена в БД: " + code));
    }

    private static UserDto toDto(User u) {
        return new UserDto(u.getId(), u.getLogin(), u.getFullName(), u.getRole().getCode().name(),
                u.isActive(), u.getCreatedAt());
    }
}

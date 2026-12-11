package com.profitability.service;

import com.profitability.domain.Client;
import com.profitability.domain.User;
import com.profitability.domain.enums.RoleCode;
import com.profitability.domain.enums.Segment;
import com.profitability.exception.BusinessRuleException;
import com.profitability.exception.NotFoundException;
import com.profitability.repository.ClientRepository;
import com.profitability.repository.UserRepository;
import com.profitability.security.AccessGuard;
import com.profitability.security.CurrentUser;
import com.profitability.util.Paging;
import com.profitability.web.dto.ClientDto;
import com.profitability.web.dto.ClientRequest;
import com.profitability.web.dto.PageResponse;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ClientService {

    private static final Map<String, String> SORT = Map.of(
            "id", "id", "name", "name", "unp", "unp", "segment", "segment", "createdAt", "createdAt");

    private final ClientRepository clients;
    private final UserRepository users;
    private final CurrentUser current;
    private final AccessGuard guard;

    /** Поиск по названию/УНП, фильтры по сегменту, менеджеру, активности; SALES видит только своих клиентов. */
    @Transactional(readOnly = true)
    public PageResponse<ClientDto> search(String q, Segment segment, Long managerId, Boolean active,
                                          Integer page, Integer size, String sort) {
        Long forced = guard.managerFilter();
        Long manager = forced != null ? forced : managerId;
        String like = (q == null || q.isBlank()) ? null : "%" + q.trim().toLowerCase() + "%";
        Specification<Client> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (like != null) {
                p.add(cb.or(cb.like(cb.lower(root.<String>get("name")), like),
                        cb.like(root.<String>get("unp"), like)));
            }
            if (segment != null) {
                p.add(cb.equal(root.get("segment"), segment));
            }
            if (manager != null) {
                p.add(cb.equal(root.get("manager").get("id"), manager));
            }
            if (active != null) {
                p.add(cb.equal(root.get("active"), active));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        Page<Client> result = clients.findAll(spec, Paging.request(page, size, sort, SORT, "name,asc"));
        return PageResponse.of(result, ClientService::toDto);
    }

    @Transactional(readOnly = true)
    public ClientDto get(Long id) {
        return toDto(accessible(id));
    }

    @Transactional
    public ClientDto create(ClientRequest r) {
        String unp = r.unp().trim();
        if (clients.existsByUnp(unp)) {
            throw new BusinessRuleException("Клиент с УНП " + unp + " уже существует");
        }
        Client c = new Client();
        c.setManager(resolveManager(r.managerId()));
        apply(c, r);
        c.setActive(r.active() == null || r.active());
        return toDto(clients.save(c));
    }

    @Transactional
    public ClientDto update(Long id, ClientRequest r) {
        Client c = accessible(id);
        String unp = r.unp().trim();
        clients.findByUnp(unp).ifPresent(other -> {
            if (!other.getId().equals(id)) {
                throw new BusinessRuleException("Клиент с УНП " + unp + " уже существует");
            }
        });
        // менеджера может менять только администратор
        if (current.hasRole("ADMIN") && r.managerId() != null) {
            c.setManager(resolveManager(r.managerId()));
        }
        apply(c, r);
        if (r.active() != null) {
            c.setActive(r.active());
        }
        return toDto(clients.save(c));
    }

    @Transactional
    public void delete(Long id) {
        Client c = clients.findById(id).orElseThrow(() -> notFound(id));
        clients.delete(c);
        clients.flush(); // нарушение FK проявится здесь и будет обработано как HTTP 409
    }

    /** Клиент с проверкой доступа (используется и другими сервисами). */
    @Transactional(readOnly = true)
    public Client accessible(Long id) {
        Client c = clients.findById(id).orElseThrow(() -> notFound(id));
        guard.checkClient(c);
        return c;
    }

    private void apply(Client c, ClientRequest r) {
        c.setName(r.name().trim());
        c.setUnp(r.unp().trim());
        c.setSegment(r.segment());
        c.setPaymentTermsDays(r.paymentTermsDays().shortValue());
    }

    private User resolveManager(Long managerId) {
        User manager;
        if (current.hasRole("SALES")) {
            manager = users.findById(current.id()).orElseThrow(() -> new NotFoundException("Пользователь не найден"));
        } else {
            if (managerId == null) {
                throw new IllegalArgumentException("Укажите менеджера (managerId)");
            }
            manager = users.findById(managerId)
                    .orElseThrow(() -> new NotFoundException("Менеджер не найден: " + managerId));
        }
        if (manager.getRole().getCode() != RoleCode.SALES) {
            throw new BusinessRuleException("Менеджером клиента может быть только пользователь с ролью SALES");
        }
        return manager;
    }

    private static NotFoundException notFound(Long id) {
        return new NotFoundException("Клиент не найден: " + id);
    }

    static ClientDto toDto(Client c) {
        return new ClientDto(c.getId(), c.getName(), c.getUnp(), c.getSegment().name(),
                c.getPaymentTermsDays(), c.getManager().getId(), c.getManager().getFullName(),
                c.isActive(), c.getCreatedAt());
    }
}

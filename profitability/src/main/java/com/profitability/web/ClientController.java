package com.profitability.web;

import com.profitability.domain.enums.Segment;
import com.profitability.service.ClientService;
import com.profitability.web.dto.ClientDto;
import com.profitability.web.dto.ClientRequest;
import com.profitability.web.dto.PageResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/clients")
@RequiredArgsConstructor
public class ClientController {

    private final ClientService clients;

    /** Поиск (q - часть названия или УНП), фильтры, сортировка (sort=name,asc | unp | segment | createdAt | id), страницы. */
    @GetMapping
    public PageResponse<ClientDto> search(@RequestParam(required = false) String q,
                                          @RequestParam(required = false) Segment segment,
                                          @RequestParam(required = false) Long managerId,
                                          @RequestParam(required = false) Boolean active,
                                          @RequestParam(required = false) Integer page,
                                          @RequestParam(required = false) Integer size,
                                          @RequestParam(required = false) String sort) {
        return clients.search(q, segment, managerId, active, page, size, sort);
    }

    @GetMapping("/{id}")
    public ClientDto get(@PathVariable Long id) {
        return clients.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','SALES')")
    public ClientDto create(@Valid @RequestBody ClientRequest request) {
        return clients.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','SALES')")
    public ClientDto update(@PathVariable Long id, @Valid @RequestBody ClientRequest request) {
        return clients.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void delete(@PathVariable Long id) {
        clients.delete(id);
    }
}

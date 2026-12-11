package com.profitability.service;

import com.profitability.domain.Product;
import com.profitability.exception.BusinessRuleException;
import com.profitability.exception.NotFoundException;
import com.profitability.repository.ProductRepository;
import com.profitability.util.Paging;
import com.profitability.web.dto.PageResponse;
import com.profitability.web.dto.ProductDto;
import com.profitability.web.dto.ProductRequest;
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
public class ProductService {

    private static final Map<String, String> SORT = Map.of(
            "id", "id", "sku", "sku", "name", "name", "unitCost", "unitCost");

    private final ProductRepository products;

    @Transactional(readOnly = true)
    public PageResponse<ProductDto> search(String q, Integer page, Integer size, String sort) {
        String like = (q == null || q.isBlank()) ? null : "%" + q.trim().toLowerCase() + "%";
        Specification<Product> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (like != null) {
                p.add(cb.or(cb.like(cb.lower(root.<String>get("name")), like),
                        cb.like(cb.lower(root.<String>get("sku")), like)));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        Page<Product> result = products.findAll(spec, Paging.request(page, size, sort, SORT, "name,asc"));
        return PageResponse.of(result, ProductService::toDto);
    }

    @Transactional(readOnly = true)
    public ProductDto get(Long id) {
        return toDto(find(id));
    }

    @Transactional
    public ProductDto create(ProductRequest r) {
        String sku = r.sku().trim();
        if (products.existsBySku(sku)) {
            throw new BusinessRuleException("Товар с артикулом " + sku + " уже существует");
        }
        Product p = new Product();
        apply(p, r);
        return toDto(products.save(p));
    }

    /** Изменение себестоимости не влияет на уже созданные строки заказов (в них хранится снимок). */
    @Transactional
    public ProductDto update(Long id, ProductRequest r) {
        Product p = find(id);
        String sku = r.sku().trim();
        products.findBySku(sku).ifPresent(other -> {
            if (!other.getId().equals(id)) {
                throw new BusinessRuleException("Товар с артикулом " + sku + " уже существует");
            }
        });
        apply(p, r);
        return toDto(products.save(p));
    }

    @Transactional
    public void delete(Long id) {
        products.delete(find(id));
        products.flush();
    }

    private Product find(Long id) {
        return products.findById(id).orElseThrow(() -> new NotFoundException("Товар не найден: " + id));
    }

    private void apply(Product p, ProductRequest r) {
        p.setSku(r.sku().trim());
        p.setName(r.name().trim());
        p.setUnit(r.unit() == null || r.unit().isBlank() ? "шт" : r.unit().trim());
        p.setUnitCost(r.unitCost());
    }

    static ProductDto toDto(Product p) {
        return new ProductDto(p.getId(), p.getSku(), p.getName(), p.getUnit(), p.getUnitCost());
    }
}

package com.profitability.repository;

import com.profitability.domain.Client;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;

public interface ClientRepository extends JpaRepository<Client, Long>, JpaSpecificationExecutor<Client> {

    boolean existsByUnp(String unp);

    Optional<Client> findByUnp(String unp);

    List<Client> findByManager_Id(Long managerId);

    List<Client> findByActiveTrue();
}

package com.profitability.repository;

import com.profitability.domain.User;
import com.profitability.domain.enums.RoleCode;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByLogin(String login);

    boolean existsByLogin(String login);

    List<User> findByRole_Code(RoleCode code);
}

package com.agentcontrol.app.organization.persistence;

import com.agentcontrol.core.organization.LocalAccountRepository;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface LocalAccountJpaRepository extends JpaRepository<LocalAccountEntity, String>, LocalAccountRepository {
    @Override
    @Query("select a.passwordHash from LocalAccountEntity a where a.username = :username")
    Optional<String> passwordHash(String username);

    @Override
    @Modifying
    @Query(value = """
            INSERT INTO local_account (username, password_hash) VALUES (:username, :passwordHash)
            ON CONFLICT (username) DO NOTHING
            """, nativeQuery = true)
    int register(String username, String passwordHash);
}

package com.example.shortener.persistence;

import com.example.shortener.persistence.LinkEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

public interface LinkEntityRepository extends JpaRepository<LinkEntity, String> {

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("update LinkEntity link set link.clickCount = link.clickCount + 1, link.lastAccessedAt = :accessedAt where link.code = :code")
    int recordClick(@Param("code") String code, @Param("accessedAt") Instant accessedAt);
}

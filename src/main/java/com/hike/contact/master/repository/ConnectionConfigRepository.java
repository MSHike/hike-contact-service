package com.hike.contact.master.repository;

import com.hike.contact.master.entity.ConnectionConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ConnectionConfigRepository extends JpaRepository<ConnectionConfig, String> {

    Optional<ConnectionConfig> findByApiDomain(String apiDomain);

    List<ConnectionConfig> findByActiveTrue();
}

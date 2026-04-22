package com.hike.contact.tenant.repository;

import com.hike.contact.tenant.entity.UserPhonebook;
import com.hike.contact.tenant.entity.UserPhonebookId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface UserPhonebookRepository extends JpaRepository<UserPhonebook, UserPhonebookId> {

    List<UserPhonebook> findByHashedPhone(String hashedPhone);

    @Modifying
    @Query(value = "INSERT INTO user_phonebook (user_id, hashed_phone, contact_name) " +
            "VALUES (:uid, :hash, :name) " +
            "ON DUPLICATE KEY UPDATE contact_name = VALUES(contact_name)",
            nativeQuery = true)
    void upsertPhonebook(
            @Param("uid") Long userId,
            @Param("hash") String hashedPhone,
            @Param("name") String contactName);
}

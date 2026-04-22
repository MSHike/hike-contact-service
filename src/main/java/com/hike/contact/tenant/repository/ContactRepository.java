package com.hike.contact.tenant.repository;

import com.hike.contact.tenant.entity.Contact;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface ContactRepository extends JpaRepository<Contact, Long> {

    @Query(value = "SELECT * FROM contacts WHERE user_id = :userId AND updated_at > :since AND (properties & :deletedBit) = 0",
            nativeQuery = true)
    List<Contact> findUpdatedSince(
            @Param("userId") Long userId,
            @Param("since") Instant since,
            @Param("deletedBit") int deletedBit);

    @Query(value = "SELECT * FROM contacts WHERE user_id = :userId AND is_forward = 0 AND (properties & :excludeMask) = 0",
            nativeQuery = true)
    List<Contact> findBackwardEntries(
            @Param("userId") Long userId,
            @Param("excludeMask") int excludeMask);

    @Modifying
    @Query(value = "INSERT INTO contacts (user_id, contact_user_id, contact_name, properties) " +
            "VALUES (:uid, :cuid, :name, :props) " +
            "ON DUPLICATE KEY UPDATE properties = VALUES(properties), contact_name = VALUES(contact_name)",
            nativeQuery = true)
    void upsertContact(
            @Param("uid") Long userId,
            @Param("cuid") Long contactUserId,
            @Param("name") String contactName,
            @Param("props") int properties);

    @Modifying
    @Query(value = "UPDATE contacts SET properties = properties | :bit WHERE user_id = :userId AND is_forward = 1",
            nativeQuery = true)
    int softDeleteForwardEntries(
            @Param("userId") Long userId,
            @Param("bit") int deletedBit);

    @Query(value = "SELECT * FROM contacts WHERE user_id = :userId AND (properties & :deletedBit) = 0",
            nativeQuery = true)
    List<Contact> findActiveByUserId(
            @Param("userId") Long userId,
            @Param("deletedBit") int deletedBit);

    /**
     * Paginated fetch of a user's active forward contacts, ordered by name (nulls last), then userId.
     * Used by GET /v1/contacts.
     */
    @Query(value = "SELECT * FROM contacts " +
            "WHERE user_id = :userId AND is_forward = 1 AND (properties & :deletedBit) = 0 " +
            "ORDER BY contact_name IS NULL, contact_name, contact_user_id " +
            "LIMIT :size OFFSET :offset",
            nativeQuery = true)
    List<Contact> findForwardContactsPage(
            @Param("userId") Long userId,
            @Param("deletedBit") int deletedBit,
            @Param("size") int size,
            @Param("offset") int offset);

    @Query(value = "SELECT COUNT(*) FROM contacts " +
            "WHERE user_id = :userId AND is_forward = 1 AND (properties & :deletedBit) = 0",
            nativeQuery = true)
    long countForwardContacts(
            @Param("userId") Long userId,
            @Param("deletedBit") int deletedBit);

    /**
     * Find one forward contact by (userId, contactUserId). Returns at most 1 row.
     * Used by POST and DELETE single-contact endpoints for existence checks.
     */
    @Query(value = "SELECT * FROM contacts " +
            "WHERE user_id = :userId AND contact_user_id = :contactUserId AND is_forward = 1 LIMIT 1",
            nativeQuery = true)
    List<Contact> findForwardContact(
            @Param("userId") Long userId,
            @Param("contactUserId") Long contactUserId);

    /**
     * Soft-delete a single forward contact by setting the IS_DELETED bit.
     * Returns the number of rows updated (0 or 1).
     */
    @Modifying
    @Query(value = "UPDATE contacts SET properties = properties | :bit " +
            "WHERE user_id = :userId AND contact_user_id = :contactUserId AND is_forward = 1",
            nativeQuery = true)
    int softDeleteForwardContact(
            @Param("userId") Long userId,
            @Param("contactUserId") Long contactUserId,
            @Param("bit") int deletedBit);

    /**
     * Paginated reverse lookup — people who have added me as their forward contact.
     * These rows are stored as my backward entries (is_forward = 0).
     * Excludes entries the current user has blocked/hidden/deleted on their side.
     */
    @Query(value = "SELECT * FROM contacts " +
            "WHERE user_id = :userId AND is_forward = 0 AND (properties & :excludeMask) = 0 " +
            "ORDER BY updated_at DESC, contact_user_id " +
            "LIMIT :size OFFSET :offset",
            nativeQuery = true)
    List<Contact> findBackwardEntriesPage(
            @Param("userId") Long userId,
            @Param("excludeMask") int excludeMask,
            @Param("size") int size,
            @Param("offset") int offset);

    @Query(value = "SELECT COUNT(*) FROM contacts " +
            "WHERE user_id = :userId AND is_forward = 0 AND (properties & :excludeMask) = 0",
            nativeQuery = true)
    long countBackwardEntries(
            @Param("userId") Long userId,
            @Param("excludeMask") int excludeMask);
}

package com.ecommerce.repository;

import com.ecommerce.entity.OtpVerification;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface OtpVerificationRepository extends JpaRepository<OtpVerification, Long> {

    Optional<OtpVerification> findTopByIdentifierAndPurposeOrderByCreatedAtDescIdDesc(
            String identifier,
            String purpose
    );

    default Optional<OtpVerification> findTopByIdentifierAndPurposeOrderByCreatedAtDesc(
            String identifier,
            String purpose
    ) {
        return findTopByIdentifierAndPurposeOrderByCreatedAtDescIdDesc(identifier, purpose);
    }
@Query(value = """
        SELECT *
        FROM otp_verifications
        WHERE identifier = :identifier
          AND purpose = :purpose
        ORDER BY created_at DESC, id DESC
        LIMIT 1
        FOR UPDATE
        """, nativeQuery = true)
Optional<OtpVerification> findLockedTopByIdentifierAndPurposeOrderByCreatedAtDescIdDesc(
        @Param("identifier") String identifier,
        @Param("purpose") String purpose
);
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OtpVerification o
            SET o.attempts = :maxAttempts
            WHERE o.identifier = :identifier
              AND o.purpose = :purpose
              AND o.verified = false
              AND o.attempts < :maxAttempts
            """)
    int invalidateUnverifiedOtps(
            @Param("identifier") String identifier,
            @Param("purpose") String purpose,
            @Param("maxAttempts") int maxAttempts
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE OtpVerification o SET o.attempts = o.attempts + 1 WHERE o.id = :id")
    int incrementAttempts(@Param("id") Long id);

    long countByIdentifierAndCreatedAtAfter(
            String identifier,
            LocalDateTime after
    );

    void deleteByIdentifier(String identifier);
}

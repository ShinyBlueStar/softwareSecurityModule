package com.sample.system.ssm.service.dataaccess.adapter;

import com.sample.system.ssm.service.dataaccess.mapper.*;
import com.sample.system.ssm.service.dataaccess.repository.*;
import com.sample.system.ssm.service.domain.enums.*;
import com.sample.system.ssm.service.domain.model.*;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StatePersistenceTest {
    private final UUID id = UUID.randomUUID();
    private final UUID card = UUID.randomUUID();
    private final Instant now = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void sessionRoundTripThenInvalidation() {
        var jpa = mock(SessionCommandJpaRepository.class);
        var mapper = new SessionDataAccessMapper();
        var repo = new SessionRepositoryImpl(jpa, mapper);
        var session = new Session(id, card, "API", "ACCESS", SessionStatus.ACTIVE, "device", now, now.plusSeconds(60));
        when(jpa.save(any())).thenAnswer(call -> call.getArgument(0));
        assertEquals(session.getExpiresAt(), repo.save(session).getExpiresAt());
        var entity = mapper.toEntity(session);
        when(jpa.findById(id)).thenReturn(Optional.of(entity));
        assertEquals(card, repo.findBySessionId(id.toString()).orElseThrow().getCardId());
        assertTrue(repo.markInvalidated(id));
        verify(jpa).save(same(entity));
        assertEquals(SessionStatus.INVALIDATED, repo.findById(id).orElseThrow().getStatus());
    }

    @Test
    void invalidSessionKeysDoNotQueryDatabase() {
        var jpa = mock(SessionCommandJpaRepository.class);
        var repo = new SessionRepositoryImpl(jpa, new SessionDataAccessMapper());
        assertTrue(repo.findBySessionId("bad-id").isEmpty());
        assertTrue(repo.findBySessionId(null).isEmpty());
        verifyNoInteractions(jpa);
    }

    @Test
    void preservesOtpAttemptsAndExpiry() {
        var jpa = mock(OtpCommandJpaRepository.class);
        var repo = new OtpRepositoryImpl(jpa);
        var code = new Otp(id, card, "digest", now, 2, OtpStatus.VALID);
        when(jpa.save(any())).thenAnswer(call -> call.getArgument(0));
        assertEquals(code, repo.save(code));
        when(jpa.markExpiredOtps(now, OtpStatus.VALID, OtpStatus.EXPIRED)).thenReturn(4);
        assertEquals(4, repo.markExpiredOtps(now));
    }

    @Test
    void revocationPreservesVersionAndIdentity() {
        var mapper = new CardSecretDataAccessMapper();
        var secret = new CardSecret(id, card, SecretType.PIN, "opaque", Optional.of("digest"),
                Optional.of("v2"), CardSecretStatus.ACTIVE, now, Optional.empty());
        var entity = mapper.toEntity(secret);
        assertEquals(secret, mapper.toDomain(entity));
        var revoked = secret.revoke();
        mapper.updateEntityFromDomain(entity, revoked);
        assertEquals(revoked, mapper.toDomain(entity));
    }

    @Test
    void lockKeepsScopeAndDeadline() {
        var mapper = new LockStateDataAccessMapper();
        var lock = new LockState(id, LockScope.CARD, card.toString(), LockReason.MANUAL_LOCK,
                Optional.of(now.plusSeconds(90)), LockStatus.ACTIVE, now, Optional.empty());
        assertEquals(lock, mapper.toDomain(mapper.toEntity(lock)));
    }

    @Test
    void auditKeepsStructuredMetadata() {
        var mapper = new AuditLogDataAccessMapper();
        var event = new AuditLog(id, AuditEventType.OTP_GENERATED, "OTP", Optional.of(card),
                "SYSTEM", now, Optional.of("{}"));
        assertEquals(event, mapper.toDomain(mapper.toEntity(event)));
    }

    @Test
    void attemptKeepsAbsentSourceAndOutcome() {
        var mapper = new ValidationAttemptDataAccessMapper();
        var attempt = new ValidationAttempt(id, card.toString(), SecretType.PIN, ValidationResult.FAIL, Optional.empty(), now);
        assertEquals(attempt, mapper.toDomain(mapper.toEntity(attempt)));
    }
}

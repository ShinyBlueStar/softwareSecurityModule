package com.sample.system.ssm.service.domain.ports.input.service.impl;

import com.sample.system.ssm.service.domain.enums.*;
import com.sample.system.ssm.service.domain.exception.SsmDomainException;
import com.sample.system.ssm.service.domain.ports.output.repository.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;

class AccessPolicyTest {
    private final UUID id = UUID.randomUUID();
    private final SessionRepository sessions = mock(SessionRepository.class);
    private final Instant start = Instant.parse("2099-01-01T00:00:00Z");
    private final SessionServiceImpl service = at(start);

    private SessionServiceImpl at(Instant instant) {
        return new SessionServiceImpl(sessions, Clock.fixed(instant, ZoneOffset.UTC));
    }

    @Test
    void sessionEndsExactlyAtThirtyMinutes() throws SsmDomainException {
        when(sessions.save(any())).thenAnswer(call -> call.getArgument(0));
        var session = service.createSession(id, null, null, "device");
        assertEquals(start.plusSeconds(1800), session.getExpiresAt());
        assertEquals("DEFAULT", session.getSessionType());
        String key = session.getSessionId().toString();
        when(sessions.findBySessionId(key)).thenReturn(Optional.of(session));
        assertTrue(at(start.plusSeconds(1799)).validateSession(key));
        assertFalse(at(start.plusSeconds(1800)).validateSession(key));
        session.expire();
        assertFalse(service.validateSession(key));
    }

    @Test
    void existingSessionPreventsSecondSave() throws SsmDomainException {
        when(sessions.save(any())).thenAnswer(call -> call.getArgument(0));
        var current = service.createSession(id, null, "ACCESS", "device");
        when(sessions.findActiveByCardId(id)).thenReturn(Optional.of(current));
        assertThrows(SsmDomainException.class, () -> service.createSession(id, null, "ACCESS", "other"));
        verify(sessions, times(1)).save(any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void missingSessionFailsLocally(String key) {
        assertFalse(service.validateSession(key));
        verifyNoInteractions(sessions);
    }

    @Test
    void invalidatesByIdAndRejectsAbsentSession() {
        when(sessions.markInvalidated(id)).thenReturn(true);
        service.invalidateSession(id);
        verify(sessions).markInvalidated(id);
        assertFalse(service.validateSession(id.toString()));
    }

    @ParameterizedTest
    @CsvSource({"2,false", "3,true", "4,true"})
    void retryBoundary(long failures, boolean blocked) {
        var repo = mock(ValidationAttemptRepository.class);
        var retry = new RetryPolicyServiceImpl(repo);
        setField(retry, "maxRetryAttempts", 3);
        setField(retry, "retryWindowMinutes", 15);
        when(repo.countFailedAttempts(eq(id.toString()), eq(SecretType.PIN), any())).thenReturn(failures);
        assertEquals(blocked, retry.isRetryLimitExceeded(id, SecretType.PIN));
        assertEquals(failures, retry.getRetryCount(id, SecretType.PIN));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void recordsOutcomeWithoutSource(boolean success) {
        var repo = mock(ValidationAttemptRepository.class);
        new RetryPolicyServiceImpl(repo).recordAttempt(id, SecretType.PIN, success, null);
        verify(repo).save(argThat(a -> a.referenceId().equals(id.toString()) && a.sourceIp().isEmpty()
                && a.result() == (success ? ValidationResult.SUCCESS : ValidationResult.FAIL)));
    }

    @Test
    void expiredLockIsIgnoredButPermanentLockRemains() {
        var repo = mock(LockStateRepository.class);
        var locks = new LockServiceImpl(repo);
        when(repo.save(any())).thenAnswer(call -> call.getArgument(0));
        var old = locks.applyTemporaryLock(LockScope.CARD, id.toString(), LockReason.MANUAL_LOCK, Duration.ofDays(-1));
        var current = locks.applyPermanentLock(LockScope.CARD, id.toString(), LockReason.MANUAL_LOCK);
        assertTrue(current.lockedUntil().isEmpty());
        when(repo.findActiveLocksForReference(id)).thenReturn(List.of(old, current));
        assertEquals(List.of(current), locks.getActiveLocks(id));
        when(repo.findActiveLock(LockScope.CARD, id)).thenReturn(Optional.of(old));
        assertFalse(locks.isLocked(LockScope.CARD, id));
        assertTrue(locks.findActiveLock(LockScope.CARD, id).isEmpty());
        when(repo.findActiveLock(LockScope.CARD, id)).thenReturn(Optional.of(current));
        assertTrue(locks.isLocked(LockScope.CARD, id));
        locks.releaseLock(id);
        verify(repo).release(id);
    }

    @ParameterizedTest
    @CsvSource({"PIN,3", "OTP,5", "CVV,5"})
    @SuppressWarnings("unchecked")
    void generationUsesSeparateLimits(String type, int limit) throws SsmDomainException {
        RedisTemplate<String, String> redis = mock(RedisTemplate.class);
        var policy = new RateLimitServiceImpl(redis);
        setField(policy, "generatePinMaxRequests", 3);
        setField(policy, "generateOtpCvvMaxRequests", 5);
        setField(policy, "generateWindowSeconds", 300);
        var keys = List.of("rate_limit:generate_" + type + ":" + id);
        when(redis.execute(any(RedisScript.class), eq(keys), eq(String.valueOf(limit)), eq("300")))
                .thenReturn(List.of(1L, (long) limit, (long) limit), List.of(0L, limit + 1L, (long) limit));
        policy.checkGenerateRateLimit(id, type);
        var error = assertThrows(SsmDomainException.class, () -> policy.checkGenerateRateLimit(id, type));
        assertEquals(429, error.getHttpStatus().value());
    }
}

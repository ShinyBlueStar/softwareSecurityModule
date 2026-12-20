package com.sample.system.ssm.service.domain.ports.input.service.impl;

import com.sample.system.ssm.service.domain.enums.*;
import com.sample.system.ssm.service.domain.exception.SsmDomainException;
import com.sample.system.ssm.service.domain.model.*;
import com.sample.system.ssm.service.domain.ports.input.service.AuditService;
import com.sample.system.ssm.service.domain.ports.output.repository.*;
import com.sample.system.ssm.service.domain.ports.output.repository.external.VaultRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CredentialLifecycleTest {
    private final UUID id = UUID.randomUUID();
    private final Card card = new Card();
    private final VaultRepository vault = mock(VaultRepository.class);
    private final OtpRepository codes = mock(OtpRepository.class);
    private final CardSecretRepository secrets = mock(CardSecretRepository.class);
    private final AuditService audit = mock(AuditService.class);
    private final OtpServiceImpl otp = new OtpServiceImpl(vault, codes, audit);
    private final PinServiceImpl pin = new PinServiceImpl(vault, secrets, audit);

    CredentialLifecycleTest() {
        card.setCardId(id);
        ReflectionTestUtils.setField(otp, "maxRetryAttempts", 3);
    }

    private Otp code(int attempts, Instant expiry, OtpStatus status) {
        return new Otp(UUID.randomUUID(), id, "digest", expiry, attempts, status);
    }

    @Test
    void rejectsSecondActiveCodeBeforeRemoteCall() throws SsmDomainException {
        when(codes.findLastByCardId(id)).thenReturn(Optional.of(code(0, Instant.MAX, OtpStatus.VALID)));
        assertThrows(SsmDomainException.class, () -> otp.generate(card));
        verifyNoInteractions(vault, audit);
        verify(codes, never()).save(any());
    }

    @Test
    void replacesExpiredCodeWithRemoteResult() throws SsmDomainException {
        var old = code(0, Instant.EPOCH, OtpStatus.VALID);
        when(codes.findLastByCardId(id)).thenReturn(Optional.of(old));
        when(vault.generateOtp(card)).thenReturn(new VaultRepository.OtpGenerationResult("opaque", "digest", Instant.MAX));
        assertEquals("opaque", otp.generate(card).getValue());
        var order = inOrder(codes, vault);
        order.verify(codes).markExpired(old.otpId());
        order.verify(vault).generateOtp(card);
        order.verify(codes).save(new Otp(null, id, "digest", Instant.MAX, 0, OtpStatus.VALID));
    }

    @ParameterizedTest
    @CsvSource({"0,false,1,VALID", "2,false,3,LOCKED", "2,true,2,USED"})
    void persistsVerificationOutcome(int attempts, boolean accepted, int count, OtpStatus status) throws SsmDomainException {
        var current = code(attempts, Instant.MAX, OtpStatus.VALID);
        when(codes.findValidByCardId(id)).thenReturn(Optional.of(current));
        when(vault.verifyOtp(card)).thenReturn(accepted);
        assertEquals(accepted, otp.verify(card));
        verify(vault).verifyOtp(card);
        verify(codes).save(new Otp(current.otpId(), id, "digest", Instant.MAX, count, status));
    }

    @ParameterizedTest
    @CsvSource({"VALID,3,false,429", "VALID,0,true,400", "USED,0,false,400", "LOCKED,3,false,400"})
    void refusesIneligibleCodesLocally(OtpStatus status, int count, boolean expired, int http) throws SsmDomainException {
        var current = code(count, expired ? Instant.EPOCH : Instant.MAX, status);
        when(codes.findValidByCardId(id)).thenReturn(Optional.of(current));
        assertEquals(http, assertThrows(SsmDomainException.class, () -> otp.verify(card)).getHttpStatus().value());
        verifyNoInteractions(vault);
        verify(codes, never()).save(any());
    }

    @Test
    void missingRecordsNeverReachVault() throws SsmDomainException {
        assertThrows(SsmDomainException.class, () -> otp.verify(card));
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(SsmDomainException.class, () -> pin.verify(card)).getHttpStatus());
        verifyNoInteractions(vault);
    }

    @Test
    void requiresCardIdentity() throws SsmDomainException {
        card.setCardId(null);
        assertThrows(SsmDomainException.class, () -> otp.generate(card));
        assertThrows(SsmDomainException.class, () -> otp.verify(card));
        assertThrows(SsmDomainException.class, () -> pin.verify(card));
        verifyNoInteractions(codes, secrets, vault);
    }

    @Test
    void remoteFailureDoesNotConsumeAnAttempt() throws SsmDomainException {
        when(codes.findValidByCardId(id)).thenReturn(Optional.of(code(1, Instant.MAX, OtpStatus.VALID)));
        when(vault.verifyOtp(card)).thenThrow(new IllegalStateException("offline"));
        var failure = assertThrows(SsmDomainException.class, () -> otp.verify(card));
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, failure.getHttpStatus());
        verify(codes, never()).save(any());
    }

    @Test
    void generationOutageDoesNotRecordSuccess() throws SsmDomainException {
        when(vault.generatePin(card)).thenThrow(new IllegalStateException("offline"));
        when(vault.generateOtp(card)).thenThrow(new IllegalStateException("offline"));
        assertThrows(SsmDomainException.class, () -> pin.generate(card));
        assertThrows(SsmDomainException.class, () -> otp.generate(card));
        verifyNoInteractions(secrets, audit);
        verify(codes, never()).save(any());
    }

    private CardSecret existing() {
        return new CardSecret(UUID.randomUUID(), id, SecretType.PIN, "old", Optional.of("stored"),
                Optional.of("v1"), CardSecretStatus.ACTIVE, Instant.EPOCH, Optional.empty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void savesRemotePinAndPreservesIdentityOnRotation(boolean rotate) throws SsmDomainException {
        var old = existing();
        if (rotate) when(secrets.findActiveByCardIdAndType(id, SecretType.PIN)).thenReturn(Optional.of(old));
        when(vault.generatePin(card)).thenReturn(new VaultRepository.PinGenerationResult("opaque", "digest"));
        when(secrets.save(any())).thenAnswer(call -> call.getArgument(0));
        assertEquals("opaque", pin.generate(card).getEncryptedPin());
        verify(secrets).save(argThat(s -> s.cardId().equals(id) && s.isActive()
                && s.encryptedValue().equals("opaque") && s.hashValue().equals(Optional.of("digest"))
                && (!rotate || (old.cardSecretId().equals(s.cardSecretId()) && old.keyVersion().equals(s.keyVersion())))));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void delegatesPinDecisionWithStoredDigest(boolean accepted) throws SsmDomainException {
        card.setValue("submitted");
        when(secrets.findActiveByCardIdAndType(id, SecretType.PIN)).thenReturn(Optional.of(existing()));
        when(vault.verifyPin(card)).thenReturn(accepted);
        assertEquals(accepted, pin.verify(card));
        verify(vault).verifyPin(argThat(c -> "submitted".equals(c.getEncryptedPin()) && "stored".equals(c.getHashedPin())));
        verify(secrets, never()).save(any());
    }
}

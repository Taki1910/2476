package com.shoecommerce.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.shoecommerce.audit.AuditWriter;
import com.shoecommerce.platform.api.BusinessConflictException;
import com.shoecommerce.platform.api.ResourceNotFoundException;

class IdentityAdministrationServiceTest {
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-29T08:00:00Z"), ZoneOffset.UTC);

    @Test
    void createAccountMapsDuplicateKeyToConflict() {
        UserAccountRepository accounts = mock(UserAccountRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode(any())).thenReturn("encoded");
        when(accounts.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("dup"));
        IdentityAdministrationService service = new IdentityAdministrationService(
                accounts, mock(AuthorityStore.class), mock(AuthorizationPolicy.class),
                encoder, mock(AuditWriter.class), FIXED_CLOCK);

        assertThatThrownBy(() -> service.createAccount(
                mock(SessionPrincipal.class), "staff@example.test", "StrongPass!2026", RoleCode.OPERATIONS))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("IDENTITY_ALREADY_EXISTS"));
    }

    @Test
    void setAccountEnabledBlocksSelfDisableAndThrowsNotFoundForMissingAccount() {
        UserAccountRepository accounts = mock(UserAccountRepository.class);
        IdentityAdministrationService service = new IdentityAdministrationService(
                accounts, mock(AuthorityStore.class), mock(AuthorizationPolicy.class),
                mock(PasswordEncoder.class), mock(AuditWriter.class), FIXED_CLOCK);
        SessionPrincipal actor = mock(SessionPrincipal.class);
        when(actor.accountId()).thenReturn(42L);

        UUID selfId = UUID.randomUUID();
        UserAccount selfAccount = mock(UserAccount.class);
        when(selfAccount.id()).thenReturn(42L);
        when(accounts.findByPublicIdForUpdate(selfId)).thenReturn(Optional.of(selfAccount));

        assertThatThrownBy(() -> service.setAccountEnabled(actor, selfId, false))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("SELF_DISABLE_FORBIDDEN"));

        UUID missingId = UUID.randomUUID();
        when(accounts.findByPublicIdForUpdate(missingId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.setAccountEnabled(actor, missingId, false))
                .isInstanceOfSatisfying(ResourceNotFoundException.class,
                        error -> assertThat(error.code()).isEqualTo("ACCOUNT_NOT_FOUND"));
    }
}

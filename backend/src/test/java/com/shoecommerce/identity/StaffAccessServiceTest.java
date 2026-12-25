package com.shoecommerce.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;

import com.shoecommerce.audit.AuditWriter;
import com.shoecommerce.branch.ScopeStore;

class StaffAccessServiceTest {

    @Test
    void setAssignmentRejectsCrossBranchStaffOutsideActorLocationScope() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UserAccountRepository accounts = mock(UserAccountRepository.class);
        AuthorityStore authorities = mock(AuthorityStore.class);
        ScopeStore scopes = mock(ScopeStore.class);
        AuthorizationPolicy authorization = mock(AuthorizationPolicy.class);
        AuditWriter audit = mock(AuditWriter.class);
        Clock clock = Clock.fixed(Instant.parse("2026-06-01T10:00:00Z"), ZoneOffset.UTC);
        StaffAccessService service = new StaffAccessService(
                jdbc, accounts, authorities, scopes, authorization, audit, clock);

        UUID branchA = UUID.randomUUID();
        UUID locationA = UUID.randomUUID();
        UUID targetPublicId = UUID.randomUUID();

        SessionPrincipal actor = mock(SessionPrincipal.class);
        when(actor.accountId()).thenReturn(1L);

        UserAccount target = mock(UserAccount.class);
        when(target.id()).thenReturn(2L);
        when(target.publicId()).thenReturn(targetPublicId);
        when(accounts.findByPublicIdForUpdate(targetPublicId)).thenReturn(Optional.of(target));
        when(authorities.roleCodes(2L)).thenReturn(Set.of("CASHIER"));
        when(scopes.hasLocationAccess(1L, locationA)).thenReturn(true);

        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(1L))).thenReturn(1);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(2L), eq(1L))).thenReturn(0);

        assertThatThrownBy(() -> service.setAssignment(actor, targetPublicId, branchA, locationA, true))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("outside the actor Location scope");

        verify(scopes, never()).setAssignment(anyLong(), anyLong(), anyLong(), eq(true), any());
        verify(audit, never()).append(any(), anyString(), anyString(), any(), any(), any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void setAssignmentAndManageableStaffRequireActiveEnabledSharedLocation() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UserAccountRepository accounts = mock(UserAccountRepository.class);
        AuthorityStore authorities = mock(AuthorityStore.class);
        ScopeStore scopes = mock(ScopeStore.class);
        AuthorizationPolicy authorization = mock(AuthorizationPolicy.class);
        AuditWriter audit = mock(AuditWriter.class);
        Clock clock = Clock.fixed(Instant.parse("2026-06-01T10:00:00Z"), ZoneOffset.UTC);
        StaffAccessService service = new StaffAccessService(
                jdbc, accounts, authorities, scopes, authorization, audit, clock);

        UUID branchA = UUID.randomUUID();
        UUID locationA = UUID.randomUUID();
        UUID targetPublicId = UUID.randomUUID();

        SessionPrincipal actor = mock(SessionPrincipal.class);
        when(actor.accountId()).thenReturn(1L);

        UserAccount target = mock(UserAccount.class);
        when(target.id()).thenReturn(2L);
        when(target.publicId()).thenReturn(targetPublicId);
        when(accounts.findByPublicIdForUpdate(targetPublicId)).thenReturn(Optional.of(target));
        when(authorities.roleCodes(2L)).thenReturn(Set.of("OPERATIONS"));
        when(scopes.hasLocationAccess(1L, locationA)).thenReturn(true);

        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(1L))).thenReturn(1);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(2L), eq(1L))).thenReturn(1);
        when(jdbc.query(anyString(), any(RowMapper.class), eq(branchA), eq(locationA)))
                .thenReturn(List.of(new long[] { 10L, 20L }));
        when(scopes.setAssignment(2L, 10L, 20L, true, clock.instant())).thenReturn(true);

        assertThat(service.setAssignment(actor, targetPublicId, branchA, locationA, true)).isTrue();
        verify(target).invalidateAuthority(clock.instant());
        verify(audit).append(eq(actor), eq("STAFF_ASSIGNMENT_GRANTED"), eq("USER_ACCOUNT"), eq(targetPublicId),
                eq(10L), eq(20L), any());

        when(jdbc.queryForList(anyString(), eq(Long.class), eq(1L), eq(1L))).thenReturn(List.of());
        service.manageableStaff(actor);
        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(sqlCaptor.capture(), eq(Long.class), eq(1L), eq(1L));
        assertThat(sqlCaptor.getValue())
                .contains("locations.enabled = 1")
                .contains("branches.enabled = 1");
    }
}

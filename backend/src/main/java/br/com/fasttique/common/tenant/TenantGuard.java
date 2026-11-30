package br.com.fasttique.common.tenant;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.repository.EventRepository;
import br.com.fasttique.common.error.DomainException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Enforces logical multi-tenant isolation: the {@code organization_id} carried
 * by the JWT must match the organization that owns the event in the route. A
 * mismatch is reported as {@code 404 EVENT_NOT_FOUND} so existence is never
 * revealed (contracts/api-contracts.md §1).
 */
@Component
public class TenantGuard {

    private final EventRepository eventRepository;
    private final TenantContext tenantContext;

    public TenantGuard(EventRepository eventRepository, TenantContext tenantContext) {
        this.eventRepository = eventRepository;
        this.tenantContext = tenantContext;
    }

    public UUID currentOrganizationId() {
        JwtAuthenticationToken token = jwtToken().orElse(null);
        if (token != null) {
            String claim = token.getToken().getClaimAsString("organization_id");
            if (claim != null && !claim.isBlank()) {
                return UUID.fromString(claim);
            }
        }
        return tenantContext.organizationId();
    }

    public UUID requireOrganizationId() {
        UUID organizationId = currentOrganizationId();
        if (organizationId == null) {
            throw new DomainException(br.com.fasttique.common.error.DomainErrorCode.UNAUTHENTICATED,
                    "Token sem organização associada.");
        }
        return organizationId;
    }

    public boolean isPlatformAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            return false;
        }
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            if ("ROLE_PLATFORM_ADMIN".equals(authority.getAuthority())) {
                return true;
            }
        }
        return false;
    }

    public Event requireEvent(UUID eventId) {
        Event event = eventRepository.findById(eventId).orElseThrow(DomainException::eventNotFound);
        if (!isPlatformAdmin()) {
            UUID organizationId = requireOrganizationId();
            if (!organizationId.equals(event.getOrganizationId())) {
                throw DomainException.eventNotFound();
            }
            tenantContext.setOrganizationId(organizationId);
        }
        return event;
    }

    public void requireOwnership(UUID organizationId) {
        if (isPlatformAdmin()) {
            return;
        }
        UUID current = requireOrganizationId();
        if (!current.equals(organizationId)) {
            throw DomainException.eventNotFound();
        }
    }

    private Optional<JwtAuthenticationToken> jwtToken() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            return Optional.of(jwt);
        }
        return Optional.empty();
    }
}

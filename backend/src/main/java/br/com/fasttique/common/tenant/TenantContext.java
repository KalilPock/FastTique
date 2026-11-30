package br.com.fasttique.common.tenant;

import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Request-scoped holder for the tenant resolved from the JWT
 * ({@code organization_id}). Kept as a simple {@link ThreadLocal} because the
 * MVP runs on virtual threads with short, stateless requests.
 */
@Component
public class TenantContext {

    private static final ThreadLocal<UUID> ORGANIZATION = new ThreadLocal<>();

    public void setOrganizationId(UUID organizationId) {
        ORGANIZATION.set(organizationId);
    }

    public UUID organizationId() {
        return ORGANIZATION.get();
    }

    public void clear() {
        ORGANIZATION.remove();
    }
}

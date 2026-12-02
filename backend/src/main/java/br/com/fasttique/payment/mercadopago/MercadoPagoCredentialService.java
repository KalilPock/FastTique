package br.com.fasttique.payment.mercadopago;

import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.repository.OrganizationRepository;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.payment.security.CredentialCipher;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;

@Service
public class MercadoPagoCredentialService {

    private final OrganizationRepository organizationRepository;
    private final CredentialCipher credentialCipher;
    private final MercadoPagoOAuthClient oauthClient;
    private final ObjectMapper objectMapper;
    private final boolean mercadoPagoMode;

    public MercadoPagoCredentialService(OrganizationRepository organizationRepository,
                                        CredentialCipher credentialCipher,
                                        MercadoPagoOAuthClient oauthClient,
                                        ObjectMapper objectMapper,
                                        @Value("${app.payment.mode:mock}") String paymentMode) {
        this.organizationRepository = organizationRepository;
        this.credentialCipher = credentialCipher;
        this.oauthClient = oauthClient;
        this.objectMapper = objectMapper;
        this.mercadoPagoMode = "mercadopago".equalsIgnoreCase(paymentMode);
    }

    public String accessToken(Organization organization) {
        MercadoPagoCredentials credentials = read(organization);
        if (credentials == null) {
            if (mercadoPagoMode) {
                throw new DomainException(DomainErrorCode.GATEWAY_UNAVAILABLE,
                        "Organização sem conta Mercado Pago conectada.");
            }
            return null;
        }
        if (!credentials.hasAccessToken() || credentials.needsRefresh(Instant.now())) {
            if (!credentials.canRefresh()) {
                throw new DomainException(DomainErrorCode.GATEWAY_UNAVAILABLE,
                        "Credencial do Mercado Pago expirada; reconecte a conta.");
            }
            MercadoPagoCredentials refreshed = oauthClient.refresh(credentials.refreshToken());
            credentials = new MercadoPagoCredentials(
                    refreshed.accessToken(),
                    refreshed.canRefresh() ? refreshed.refreshToken() : credentials.refreshToken(),
                    refreshed.expiresAt(),
                    refreshed.accountId() != null ? refreshed.accountId() : credentials.accountId());
            store(organization, credentials);
        }
        if (!credentials.hasAccessToken()) {
            throw new DomainException(DomainErrorCode.GATEWAY_UNAVAILABLE,
                    "Credencial do Mercado Pago inválida; reconecte a conta.");
        }
        return credentials.accessToken();
    }

    public void store(Organization organization, MercadoPagoCredentials credentials) {
        try {
            organization.setGatewayCredentialsEnc(
                    credentialCipher.encrypt(objectMapper.writeValueAsString(credentials)));
            if (organization.getGatewayOnboardedAt() == null) {
                organization.setGatewayOnboardedAt(Instant.now());
            }
            if (StringUtils.hasText(credentials.accountId())) {
                organization.setGatewayAccountId(credentials.accountId());
            }
            organizationRepository.save(organization);
        } catch (Exception exception) {
            throw new IllegalStateException("Falha ao persistir credencial do Mercado Pago", exception);
        }
    }

    MercadoPagoCredentials read(Organization organization) {
        byte[] encrypted = organization.getGatewayCredentialsEnc();
        if (encrypted == null || encrypted.length == 0) {
            return null;
        }
        String raw = credentialCipher.decrypt(encrypted);
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        if (!raw.trim().startsWith("{")) {
            return new MercadoPagoCredentials(raw.trim(), null, null, null);
        }
        try {
            MercadoPagoCredentials credentials = objectMapper.readValue(raw, MercadoPagoCredentials.class);
            return credentials.hasAccessToken() || credentials.canRefresh() ? credentials : null;
        } catch (Exception exception) {
            throw new DomainException(DomainErrorCode.GATEWAY_UNAVAILABLE,
                    "Credencial do Mercado Pago inválida; reconecte a conta.");
        }
    }
}

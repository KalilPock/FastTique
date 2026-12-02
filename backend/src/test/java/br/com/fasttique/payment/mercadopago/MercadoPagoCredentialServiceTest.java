package br.com.fasttique.payment.mercadopago;

import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.repository.OrganizationRepository;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.payment.security.CredentialCipher;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MercadoPagoCredentialServiceTest {

    private final OrganizationRepository repository = mock(OrganizationRepository.class);
    private final MercadoPagoOAuthClient oauthClient = mock(MercadoPagoOAuthClient.class);
    private final CredentialCipher cipher = new CredentialCipher("0123456789abcdef0123456789abcdef");
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final MercadoPagoCredentialService service =
            new MercadoPagoCredentialService(repository, cipher, oauthClient, objectMapper, "mercadopago");

    @Test
    void refreshesExpiredCredentialAndPersistsIt() throws Exception {
        Organization organization = new Organization();
        MercadoPagoCredentials expired = new MercadoPagoCredentials(
                "expired-access", "refresh-1", Instant.now().minusSeconds(60), "123");
        organization.setGatewayCredentialsEnc(
                cipher.encrypt(objectMapper.writeValueAsString(expired)));
        when(oauthClient.refresh("refresh-1")).thenReturn(new MercadoPagoCredentials(
                "fresh-access", "refresh-2", Instant.now().plusSeconds(3600), "123"));

        assertEquals("fresh-access", service.accessToken(organization));
        verify(repository).save(organization);
    }

    @Test
    void rejectsOrganizationWithoutCredentialInMercadoPagoMode() {
        assertThrows(DomainException.class, () -> service.accessToken(new Organization()));
    }

    @Test
    void acceptsLegacyPlainAccessToken() {
        Organization organization = new Organization();
        organization.setGatewayCredentialsEnc(cipher.encrypt("legacy-token"));

        assertEquals("legacy-token", service.accessToken(organization));
    }
}

package br.com.fasttique.payment;

import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.payment.mercadopago.MercadoPagoOAuthStateService;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MercadoPagoOAuthStateServiceTest {

    private final MercadoPagoOAuthStateService service =
            new MercadoPagoOAuthStateService("0123456789abcdef0123456789abcdef");

    @Test
    void roundTripsOrganizationId() {
        UUID organizationId = UUID.randomUUID();

        assertEquals(organizationId, service.validate(service.create(organizationId)));
    }

    @Test
    void rejectsTamperedState() {
        String state = service.create(UUID.randomUUID());

        assertThrows(DomainException.class, () -> service.validate(state + "0"));
        assertThrows(DomainException.class, () -> service.validate("not-a-state"));
        assertThrows(DomainException.class, () -> service.validate(null));
    }
}

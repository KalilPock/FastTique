package br.com.fasttique.ticketing;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.common.util.TokenGenerator;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.service.CheckoutService;
import br.com.fasttique.support.PostgresSpringSupport;
import br.com.fasttique.ticketing.domain.IssuanceMode;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketCategory;
import br.com.fasttique.ticketing.domain.TicketStatus;
import br.com.fasttique.ticketing.service.TicketIssuanceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T071: Magic Link PDF resolves order tokens and courtesy tokens, returns 404
 * for unknown tokens and 409 for unpaid orders.
 */
@AutoConfigureMockMvc
class MagicLinkIT extends PostgresSpringSupport {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CheckoutService checkoutService;

    @Autowired
    private TicketIssuanceService ticketIssuanceService;

    @Test
    void paidOrderTokenDownloadsPdf() throws Exception {
        Order order = paidOrder(2);

        MvcResult result = mockMvc.perform(
                        get("/api/v1/public/orders/{token}/pdf", order.getAccessToken()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andReturn();

        byte[] body = result.getResponse().getContentAsByteArray();
        assertTrue(body.length > 4);
        assertEquals('%', body[0]);
        assertEquals('P', body[1]);
        assertEquals('D', body[2]);
        assertEquals('F', body[3]);
    }

    @Test
    void courtesyTicketTokenDownloadsPdf() throws Exception {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        Ticket courtesy = courtesyTicket(event, IssuanceMode.QR);

        mockMvc.perform(get("/api/v1/public/orders/{token}/pdf", courtesy.getAccessToken()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));
    }

    @Test
    void unknownTokenReturns404() throws Exception {
        mockMvc.perform(get("/api/v1/public/orders/{token}/pdf", "token-inexistente"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
    }

    @Test
    void unpaidOrderReturns409() throws Exception {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        newLot(event, "Lote", (short) 1, 5000, 3, 3, null);
        Order pending = checkoutService.checkout(command(event, 1)).order();

        mockMvc.perform(get("/api/v1/public/orders/{token}/pdf", pending.getAccessToken()))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    private Order paidOrder(int quantity) {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        newLot(event, "Lote", (short) 1, 5000, 5, 5, null);
        Order order = checkoutService.checkout(command(event, quantity)).order();
        order.setStatus(OrderStatus.PAID);
        order.setPaidAt(Instant.now());
        orders.saveAndFlush(order);
        ticketIssuanceService.issueForOrder(order);
        return orders.findById(order.getId()).orElseThrow();
    }

    private Ticket courtesyTicket(Event event, IssuanceMode mode) {
        Ticket ticket = new Ticket();
        ticket.setOrganizationId(event.getOrganizationId());
        ticket.setEventId(event.getId());
        ticket.setTicketIndex((short) 1);
        ticket.setCategory(TicketCategory.COURTESY);
        ticket.setIssuanceMode(mode);
        ticket.setHolderName("Convidado Especial");
        ticket.setQrToken(TokenGenerator.newUuid());
        ticket.setAccessToken(TokenGenerator.newToken());
        ticket.setStatus(TicketStatus.VALID);
        return tickets.saveAndFlush(ticket);
    }
}

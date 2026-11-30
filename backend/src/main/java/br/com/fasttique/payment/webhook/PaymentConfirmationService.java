package br.com.fasttique.payment.webhook;

import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.notification.TransactionalEmailService;
import br.com.fasttique.ops.ErrorAlertNotifier;
import br.com.fasttique.payment.port.GatewayPayment;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.repository.OrderRepository;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketStatus;
import br.com.fasttique.ticketing.repository.TicketRepository;
import br.com.fasttique.ticketing.service.TicketIssuanceService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Idempotent payment confirmation (data-model.md §4.3). The order row lock makes
 * concurrent/duplicate webhooks serialize: exactly one transitions to
 * {@code PAID} and issues N unique tickets.
 */
@Service
public class PaymentConfirmationService {

    private final OrderRepository orderRepository;
    private final TicketRepository ticketRepository;
    private final TicketIssuanceService ticketIssuanceService;
    private final TransactionalEmailService transactionalEmailService;
    private final ErrorAlertNotifier alertNotifier;

    public PaymentConfirmationService(OrderRepository orderRepository,
                                      TicketRepository ticketRepository,
                                      TicketIssuanceService ticketIssuanceService,
                                      TransactionalEmailService transactionalEmailService,
                                      ErrorAlertNotifier alertNotifier) {
        this.orderRepository = orderRepository;
        this.ticketRepository = ticketRepository;
        this.ticketIssuanceService = ticketIssuanceService;
        this.transactionalEmailService = transactionalEmailService;
        this.alertNotifier = alertNotifier;
    }

    @Transactional
    public ConfirmationResult confirm(UUID orderId, GatewayPayment payment) {
        Order order = orderRepository.lockById(orderId)
                .orElseThrow(DomainException::orderNotFound);

        if (order.getStatus() == OrderStatus.PAID
                || order.getStatus() == OrderStatus.PAID_LATE
                || order.getStatus() == OrderStatus.REFUNDED) {
            return ConfirmationResult.ALREADY_PROCESSED;
        }
        if (payment.externalReference() != null
                && !payment.externalReference().isBlank()
                && !payment.externalReference().equals(orderId.toString())) {
            alertNotifier.notifyError("webhook-reference-mismatch",
                    "external_reference divergente no pedido " + orderId
                            + ": recebido " + payment.externalReference());
            return ConfirmationResult.AMOUNT_MISMATCH;
        }
        if (payment.amountCents() != order.getTotalChargedCents()) {
            alertNotifier.notifyError("webhook-amount-mismatch",
                    "Valor pago divergente no pedido " + orderId
                            + ": esperado " + order.getTotalChargedCents()
                            + ", recebido " + payment.amountCents());
            return ConfirmationResult.AMOUNT_MISMATCH;
        }

        if (order.getStatus() == OrderStatus.PENDING_PAYMENT) {
            markPaid(order, payment);
            orderRepository.save(order);
            ticketIssuanceService.issueForOrder(order);
            transactionalEmailService.scheduleOrderTicketsEmail(order.getId());
            return ConfirmationResult.PAID;
        }

        if (order.getStatus() == OrderStatus.EXPIRED || order.getStatus() == OrderStatus.CANCELLED) {
            OrderStatus previous = order.getStatus();
            markPaid(order, payment);
            order.setStatus(OrderStatus.PAID_LATE);
            orderRepository.save(order);
            alertNotifier.notifyError("paid-late",
                    "Pagamento tardio recebido para pedido " + orderId + " (status anterior: " + previous + ")");
            return ConfirmationResult.PAID_LATE;
        }

        return ConfirmationResult.IGNORED;
    }

    @Transactional
    public ConfirmationResult refund(UUID orderId, String reason) {
        Order order = orderRepository.lockById(orderId)
                .orElseThrow(DomainException::orderNotFound);
        if (order.getStatus() == OrderStatus.REFUNDED) {
            return ConfirmationResult.ALREADY_PROCESSED;
        }
        if (order.getStatus() != OrderStatus.PAID && order.getStatus() != OrderStatus.PAID_LATE) {
            return ConfirmationResult.IGNORED;
        }

        order.setStatus(OrderStatus.REFUNDED);
        orderRepository.save(order);

        List<Ticket> tickets = ticketRepository.findByOrderId(order.getId());
        Instant now = Instant.now();
        for (Ticket ticket : tickets) {
            if (ticket.getStatus() == TicketStatus.VALID) {
                ticket.setStatus(TicketStatus.CANCELLED);
                ticket.setCancelledAt(now);
                ticket.setCancelReason(reason == null ? "Estorno do pagamento" : reason);
                ticketRepository.save(ticket);
            } else if (ticket.getStatus() == TicketStatus.CHECKED_IN) {
                alertNotifier.notifyError("refund-checked-in",
                        "Estorno de pedido com ingresso já utilizado: " + ticket.getId());
            }
        }
        return ConfirmationResult.REFUNDED;
    }

    private void markPaid(Order order, GatewayPayment payment) {
        int gatewayFee = payment.gatewayFeeCents() == null ? 0 : payment.gatewayFeeCents();
        order.setStatus(OrderStatus.PAID);
        order.setPaidAt(payment.approvedAt() == null ? Instant.now() : payment.approvedAt());
        if (order.getGatewayPaymentId() == null) {
            order.setGatewayPaymentId(payment.gatewayPaymentId());
        }
        order.setGatewayFeeCents(gatewayFee);
        order.setOrganizerNetCents(order.getTotalChargedCents() - order.getPlatformFeeCents() - gatewayFee);
    }
}

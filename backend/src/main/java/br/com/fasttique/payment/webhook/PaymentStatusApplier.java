package br.com.fasttique.payment.webhook;

import br.com.fasttique.payment.port.GatewayPayment;
import br.com.fasttique.sales.domain.Order;
import org.springframework.stereotype.Service;

/**
 * Applies the authoritative gateway payment status to an order. Shared by the
 * webhook pipeline and the active reconciliation job so both paths follow the
 * exact same idempotent transition rules (data-model.md §4.3).
 */
@Service
public class PaymentStatusApplier {

    private final PaymentConfirmationService confirmationService;

    public PaymentStatusApplier(PaymentConfirmationService confirmationService) {
        this.confirmationService = confirmationService;
    }

    public WebhookOutcome apply(Order order, GatewayPayment payment) {
        String status = payment.status() == null ? "" : payment.status();
        if ("approved".equals(status)) {
            return switch (confirmationService.confirm(order.getId(), payment)) {
                case PAID -> WebhookOutcome.PROCESSED;
                case PAID_LATE -> WebhookOutcome.MANUAL_REVIEW;
                case ALREADY_PROCESSED -> WebhookOutcome.DUPLICATE;
                case AMOUNT_MISMATCH -> WebhookOutcome.MANUAL_REVIEW;
                case REFUNDED, IGNORED -> WebhookOutcome.IGNORED;
            };
        }
        if ("refunded".equals(status) || "charged_back".equals(status)) {
            confirmationService.refund(order.getId(), "Gateway: " + status);
            return WebhookOutcome.PROCESSED;
        }
        return WebhookOutcome.IGNORED;
    }
}

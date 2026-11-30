package br.com.fasttique.payment.port;

import java.util.Map;

/**
 * Strategy boundary for payment gateways (Constitution Principle II). The
 * domain never imports a gateway SDK; an adapter (Mercado Pago first, Efí as
 * fallback) implements this port.
 */
public interface PaymentGatewayPort {

    GatewayProvider provider();

    PixCharge createPixCharge(CreatePixChargeCommand command);

    GatewayPayment fetchPayment(String gatewayPaymentId, String organizerAccessToken);

    WebhookVerification verifyWebhook(String rawBody,
                                      Map<String, String> headers,
                                      Map<String, String> queryParams);
}

package br.com.fasttique.payment.mercadopago;

import br.com.fasttique.common.util.MoneyFormat;
import br.com.fasttique.payment.port.CreatePixChargeCommand;
import br.com.fasttique.payment.port.GatewayPayment;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.payment.port.PaymentGatewayPort;
import br.com.fasttique.payment.port.PixCharge;
import br.com.fasttique.payment.port.WebhookVerification;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Mercado Pago Pix adapter with marketplace split ({@code application_fee}).
 * Activated only with {@code app.payment.mode=mercadopago}; the R1 sandbox
 * checklist (T012) must be green before enabling it with real money.
 */
@Component
@ConditionalOnProperty(name = "app.payment.mode", havingValue = "mercadopago")
public class MercadoPagoGateway implements PaymentGatewayPort {

    private static final Duration MINIMUM_GATEWAY_EXPIRATION = Duration.ofMinutes(31);

    private final MercadoPagoClient client;
    private final MercadoPagoWebhookVerifier webhookVerifier;
    private final String notificationUrl;
    private final String testPayerEmail;

    public MercadoPagoGateway(MercadoPagoClient client,
                              MercadoPagoWebhookVerifier webhookVerifier,
                              @Value("${app.mercado-pago.notification-url:}") String notificationUrl,
                              @Value("${app.mercado-pago.test-payer-email:}") String testPayerEmail) {
        this.client = client;
        this.webhookVerifier = webhookVerifier;
        this.notificationUrl = notificationUrl;
        this.testPayerEmail = testPayerEmail;
    }

    @Override
    public GatewayProvider provider() {
        return GatewayProvider.MERCADO_PAGO;
    }

    @Override
    public PixCharge createPixCharge(CreatePixChargeCommand command) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("transaction_amount", MoneyFormat.toDecimal(command.totalChargedCents()));
        body.put("description", command.description());
        body.put("payment_method_id", "pix");
        body.put("external_reference", command.orderId().toString());
        if (hasSafeGatewayExpiration(command.expiresAt())) {
            body.put("date_of_expiration", command.expiresAt().toString());
        }
        if (command.platformFeeCents() > 0) {
            body.put("application_fee", MoneyFormat.toDecimal(command.platformFeeCents()));
        }
        if (notificationUrl != null && !notificationUrl.isBlank()) {
            body.put("notification_url", notificationUrl);
        }
        body.put("payer", payer(command));

        JsonNode response = client.createPayment(
                command.organizerAccessToken(), command.orderId().toString(), body);
        String paymentId = response.path("id").asText();
        String copyPaste = response.path("point_of_interaction")
                .path("transaction_data").path("qr_code").asText(null);
        String status = response.path("status").asText("pending");
        Instant expiresAt = command.expiresAt();
        String responseExpiration = response.path("date_of_expiration").asText(null);
        if (responseExpiration != null && !responseExpiration.isBlank()) {
            expiresAt = Instant.parse(responseExpiration);
        }
        return new PixCharge(paymentId, copyPaste, expiresAt, status);
    }

    @Override
    public GatewayPayment fetchPayment(String gatewayPaymentId, String organizerAccessToken) {
        JsonNode response = client.getPayment(organizerAccessToken, gatewayPaymentId);
        int amountCents = MoneyFormat.fromDecimal(
                response.path("transaction_amount").decimalValue());
        Integer gatewayFee = gatewayFeeCents(response, amountCents);
        String approvedAt = response.path("date_approved").asText(null);
        return new GatewayPayment(
                response.path("id").asText(gatewayPaymentId),
                response.path("external_reference").asText(null),
                response.path("status").asText("pending"),
                amountCents,
                gatewayFee,
                approvedAt == null || approvedAt.isBlank() ? null : Instant.parse(approvedAt));
    }

    @Override
    public WebhookVerification verifyWebhook(String rawBody,
                                             Map<String, String> headers,
                                             Map<String, String> queryParams) {
        return webhookVerifier.verify(rawBody, headers, queryParams);
    }

    public void cancelPayment(String gatewayPaymentId, String organizerAccessToken) {
        client.cancelPayment(organizerAccessToken, gatewayPaymentId);
    }

    private boolean hasSafeGatewayExpiration(Instant expiresAt) {
        if (expiresAt == null) {
            return false;
        }
        return expiresAt.isAfter(Instant.now().plus(MINIMUM_GATEWAY_EXPIRATION));
    }

    private Map<String, Object> payer(CreatePixChargeCommand command) {
        Map<String, Object> payer = new LinkedHashMap<>();
        // In Mercado Pago's Sandbox the payer e-mail must belong to a test
        // buyer account; with a live customer e-mail the API rejects the charge
        // before generating the Pix QR (user_allowed_only_in_test). Leave
        // MP_TEST_PAYER_EMAIL empty in production.
        String email = StringUtils.hasText(testPayerEmail) ? testPayerEmail : command.payerEmail();
        payer.put("email", email);
        String name = command.payerName() == null ? "" : command.payerName().trim();
        int split = name.indexOf(' ');
        payer.put("first_name", split > 0 ? name.substring(0, split) : name);
        if (split > 0) {
            payer.put("last_name", name.substring(split + 1));
        }
        Map<String, Object> identification = new LinkedHashMap<>();
        identification.put("type", "CPF");
        identification.put("number", command.payerCpf());
        payer.put("identification", identification);
        return payer;
    }

    /**
     * Fees borne by the organizer only. Buyer-paid fees (pix fee charged on top of
     * the ticket price) must never reduce the organizer's net. Prefers the
     * authoritative {@code transaction_details.net_received_amount}, falling back
     * to {@code fee_details} filtered by {@code fee_payer}.
     */
    private Integer gatewayFeeCents(JsonNode response, int amountCents) {
        Integer fromDetails = sumSellerFeeDetails(response.path("fee_details"));
        if (fromDetails != null) {
            return fromDetails;
        }
        JsonNode netReceived = response.path("transaction_details").path("net_received_amount");
        if (netReceived.isNumber()) {
            int netCents = MoneyFormat.fromDecimal(netReceived.decimalValue());
            int applicationFeeCents = MoneyFormat.fromDecimal(
                    response.path("application_fee").decimalValue());
            int sellerFee = amountCents - netCents - applicationFeeCents;
            return sellerFee > 0 ? sellerFee : null;
        }
        return null;
    }

    private Integer sumSellerFeeDetails(JsonNode feeDetails) {
        if (!feeDetails.isArray()) {
            return null;
        }
        int total = 0;
        for (JsonNode detail : feeDetails) {
            String payer = detail.path("fee_payer").asText("").toLowerCase(java.util.Locale.ROOT);
            if (payer.equals("buyer") || payer.equals("payer")) {
                continue;
            }
            total += MoneyFormat.fromDecimal(detail.path("amount").decimalValue());
        }
        return total;
    }
}

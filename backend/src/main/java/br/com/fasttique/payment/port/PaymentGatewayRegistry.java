package br.com.fasttique.payment.port;

import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Resolves the active {@link PaymentGatewayPort} (Strategy). Exactly one adapter
 * per provider is active, selected by {@code app.payment.mode} (mock by default,
 * Mercado Pago when enabled after the R1 sandbox gate).
 */
@Component
public class PaymentGatewayRegistry {

    private final Map<GatewayProvider, PaymentGatewayPort> gateways = new EnumMap<>(GatewayProvider.class);

    public PaymentGatewayRegistry(List<PaymentGatewayPort> adapters) {
        for (PaymentGatewayPort adapter : adapters) {
            gateways.put(adapter.provider(), adapter);
        }
    }

    public PaymentGatewayPort resolve(GatewayProvider provider) {
        PaymentGatewayPort gateway = gateways.get(provider);
        if (gateway == null) {
            throw new DomainException(DomainErrorCode.GATEWAY_UNAVAILABLE,
                    "Gateway de pagamento não configurado: " + provider);
        }
        return gateway;
    }

    public PaymentGatewayPort resolve(String providerSlug) {
        return resolve(fromSlug(providerSlug));
    }

    public GatewayProvider fromSlug(String providerSlug) {
        String normalized = providerSlug == null ? "" : providerSlug.toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "mercadopago", "mercado-pago", "mercadopago_pix" -> GatewayProvider.MERCADO_PAGO;
            case "efi" -> GatewayProvider.EFI;
            default -> throw new DomainException(DomainErrorCode.VALIDATION_ERROR,
                    "Provedor de webhook desconhecido: " + providerSlug);
        };
    }
}

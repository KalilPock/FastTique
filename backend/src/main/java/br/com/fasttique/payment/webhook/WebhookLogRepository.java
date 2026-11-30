package br.com.fasttique.payment.webhook;

import br.com.fasttique.payment.port.GatewayProvider;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface WebhookLogRepository extends JpaRepository<WebhookLog, Long> {

    List<WebhookLog> findByProviderAndExternalId(GatewayProvider provider, String externalId);
}

package br.com.fasttique.payment.webhook;

import br.com.fasttique.payment.port.GatewayProvider;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface WebhookLogRepository extends JpaRepository<WebhookLog, Long> {

    List<WebhookLog> findByProviderAndExternalId(GatewayProvider provider, String externalId);

    @Query(value = "select redact_webhook_logs_before(:cutoff)", nativeQuery = true)
    int redactBefore(@Param("cutoff") Instant cutoff);
}

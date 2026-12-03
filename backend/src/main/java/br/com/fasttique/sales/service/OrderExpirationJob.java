package br.com.fasttique.sales.service;

import br.com.fasttique.payment.mercadopago.MercadoPagoExpirationCancellationService;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Returns stock of unpaid Pix reservations every 30 s (data-model.md §4.2).
 */
@Component
public class OrderExpirationJob {

    private static final Logger log = LoggerFactory.getLogger(OrderExpirationJob.class);

    private final OrderRepository orderRepository;
    private final OrderExpirationService expirationService;
    private final ObjectProvider<MercadoPagoExpirationCancellationService> cancellationServices;

    public OrderExpirationJob(OrderRepository orderRepository,
                              OrderExpirationService expirationService,
                              ObjectProvider<MercadoPagoExpirationCancellationService> cancellationServices) {
        this.orderRepository = orderRepository;
        this.expirationService = expirationService;
        this.cancellationServices = cancellationServices;
    }

    @Scheduled(fixedDelayString = "${app.sales.expiration-interval-ms:30000}")
    public void expirePendingOrders() {
        List<Order> expired = orderRepository.findExpiredPending(Instant.now());
        for (Order order : expired) {
            try {
                if (expirationService.expire(order.getId())) {
                    MercadoPagoExpirationCancellationService cancellation =
                            cancellationServices.getIfAvailable();
                    if (cancellation != null) {
                        cancellation.cancel(order);
                    }
                }
            } catch (RuntimeException exception) {
                log.warn("Falha ao expirar pedido {}: {}", order.getId(), exception.getMessage());
            }
        }
    }
}

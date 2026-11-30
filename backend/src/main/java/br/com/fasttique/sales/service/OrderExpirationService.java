package br.com.fasttique.sales.service;

import br.com.fasttique.catalog.repository.TicketLotRepository;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Expires a single unpaid order and returns its stock (data-model.md §4.2). The
 * row lock on the order serializes this against a late payment confirmation.
 */
@Service
public class OrderExpirationService {

    private final OrderRepository orderRepository;
    private final TicketLotRepository ticketLotRepository;

    public OrderExpirationService(OrderRepository orderRepository,
                                  TicketLotRepository ticketLotRepository) {
        this.orderRepository = orderRepository;
        this.ticketLotRepository = ticketLotRepository;
    }

    @Transactional
    public boolean expire(UUID orderId) {
        Order order = orderRepository.lockById(orderId).orElse(null);
        if (order == null
                || order.getStatus() != OrderStatus.PENDING_PAYMENT
                || order.getExpiresAt().isAfter(Instant.now())) {
            return false;
        }
        order.setStatus(OrderStatus.EXPIRED);
        order.setExpiredAt(Instant.now());
        orderRepository.save(order);

        ticketLotRepository.lockById(order.getTicketLotId())
                .ifPresent(lot -> OrderCompensationService.releaseStock(lot, order.getQuantity()));
        return true;
    }
}

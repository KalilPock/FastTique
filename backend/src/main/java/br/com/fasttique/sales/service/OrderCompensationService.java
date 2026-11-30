package br.com.fasttique.sales.service;

import br.com.fasttique.catalog.domain.TicketLot;
import br.com.fasttique.catalog.repository.TicketLotRepository;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Compensates a reservation when the Pix charge cannot be created: cancels the
 * order and returns its stock to the exact lot (plan.md D9).
 */
@Service
public class OrderCompensationService {

    private final OrderRepository orderRepository;
    private final TicketLotRepository ticketLotRepository;

    public OrderCompensationService(OrderRepository orderRepository,
                                    TicketLotRepository ticketLotRepository) {
        this.orderRepository = orderRepository;
        this.ticketLotRepository = ticketLotRepository;
    }

    @Transactional
    public void cancelAndRelease(UUID orderId) {
        Order order = orderRepository.lockById(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            return;
        }
        order.setStatus(OrderStatus.CANCELLED);
        orderRepository.save(order);

        ticketLotRepository.lockById(order.getTicketLotId())
                .ifPresent(lot -> releaseStock(lot, order.getQuantity()));
    }

    static void releaseStock(TicketLot lot, int quantity) {
        int restored = lot.getAvailableStock() + quantity;
        lot.setAvailableStock(Math.min(restored, lot.getCapacity()));
    }
}

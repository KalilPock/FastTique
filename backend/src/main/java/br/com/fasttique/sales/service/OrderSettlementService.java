package br.com.fasttique.sales.service;

import br.com.fasttique.payment.port.PixCharge;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Persists the Pix charge returned by the gateway after the reservation
 * transaction has committed (contracts §3.2, plan.md D9).
 */
@Service
public class OrderSettlementService {

    private final OrderRepository orderRepository;

    public OrderSettlementService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Transactional
    public Order savePixCharge(UUID orderId, PixCharge charge) {
        Order order = orderRepository.lockById(orderId)
                .orElseThrow(br.com.fasttique.common.error.DomainException::orderNotFound);
        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            return order;
        }
        order.setGatewayPaymentId(charge.gatewayPaymentId());
        order.setPixCopyPaste(charge.copyPaste());
        if (charge.expiresAt() != null) {
            order.setExpiresAt(charge.expiresAt());
        }
        return orderRepository.save(order);
    }
}

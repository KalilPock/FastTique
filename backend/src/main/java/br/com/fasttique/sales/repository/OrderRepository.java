package br.com.fasttique.sales.repository;

import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.sales.domain.EmailStatus;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    Optional<Order> findByAccessToken(String accessToken);

    Optional<Order> findByEventIdAndIdempotencyKey(UUID eventId, UUID idempotencyKey);

    Optional<Order> findByGatewayAndGatewayPaymentId(GatewayProvider gateway, String gatewayPaymentId);

    List<Order> findByEventIdAndStatus(UUID eventId, OrderStatus status);

    Optional<Order> findByIdAndEventId(UUID id, UUID eventId);

    List<Order> findByEventIdOrderByCreatedAtDesc(UUID eventId);

    List<Order> findByEventIdAndEmailStatusOrderByCreatedAtDesc(UUID eventId, EmailStatus emailStatus);

    long countByEventIdAndStatus(UUID eventId, OrderStatus status);

    long countByEventIdAndEmailStatus(UUID eventId, EmailStatus emailStatus);

    long countByEventIdAndBuyerCpfAndStatus(UUID eventId, String buyerCpf, OrderStatus status);

    @Query("""
            select o from Order o
             where o.eventId = :eventId
               and o.buyerCpf = :cpf
               and o.status = br.com.fasttique.sales.domain.OrderStatus.PENDING_PAYMENT
             order by o.createdAt asc
            """)
    List<Order> findPendingByCpf(@Param("eventId") UUID eventId, @Param("cpf") String cpf);

    @Query("""
            select o from Order o
             where o.status = br.com.fasttique.sales.domain.OrderStatus.PENDING_PAYMENT
               and o.expiresAt <= :now
             order by o.expiresAt asc
            """)
    List<Order> findExpiredPending(@Param("now") Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> lockById(@Param("id") UUID id);

    @Query("""
            select o from Order o
             where o.gateway is not null
               and o.gatewayPaymentId is not null
               and (
                    (o.status = br.com.fasttique.sales.domain.OrderStatus.PENDING_PAYMENT
                     and o.updatedAt <= :pendingCutoff)
                 or (o.status in (br.com.fasttique.sales.domain.OrderStatus.EXPIRED,
                                  br.com.fasttique.sales.domain.OrderStatus.CANCELLED)
                     and o.updatedAt >= :lateSince)
               )
             order by o.updatedAt asc
            """)
    List<Order> findReconcilable(@Param("pendingCutoff") Instant pendingCutoff,
                                 @Param("lateSince") Instant lateSince,
                                 Pageable pageable);
}

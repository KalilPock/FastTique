package br.com.fasttique.sales.service;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.EventStatus;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.domain.TicketLot;
import br.com.fasttique.catalog.repository.EventRepository;
import br.com.fasttique.catalog.repository.OrganizationRepository;
import br.com.fasttique.catalog.repository.TicketLotRepository;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.common.util.Cpf;
import br.com.fasttique.common.util.TokenGenerator;
import br.com.fasttique.sales.domain.FeeSnapshot;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Atomic stock reservation (data-model.md §4.1). Locks every lot of the event
 * in deterministic {@code sequence_order} order, acting as a per-event mutex so
 * the last ticket can never be oversold and lot turnover never charges with a
 * stale price. No external HTTP happens inside this transaction (plan.md D9).
 */
@Service
public class ReservationService {

    /** D11: hard cap per order even if the event is configured higher. */
    private static final int HARD_MAX_TICKETS_PER_ORDER = 6;
    /** D11: at most two pending Pix orders per CPF/event. */
    private static final int MAX_PENDING_ORDERS_PER_CPF = 2;

    private final EventRepository eventRepository;
    private final OrganizationRepository organizationRepository;
    private final TicketLotRepository ticketLotRepository;
    private final OrderRepository orderRepository;
    private final FeeRuleResolver feeRuleResolver;
    private final FeeCalculator feeCalculator;

    public ReservationService(EventRepository eventRepository,
                              OrganizationRepository organizationRepository,
                              TicketLotRepository ticketLotRepository,
                              OrderRepository orderRepository,
                              FeeRuleResolver feeRuleResolver,
                              FeeCalculator feeCalculator) {
        this.eventRepository = eventRepository;
        this.organizationRepository = organizationRepository;
        this.ticketLotRepository = ticketLotRepository;
        this.orderRepository = orderRepository;
        this.feeRuleResolver = feeRuleResolver;
        this.feeCalculator = feeCalculator;
    }

    @Transactional
    public ReservationResult reserve(ReservationCommand command) {
        Event event = eventRepository.findBySlugAndStatus(command.eventSlug(), EventStatus.PUBLISHED)
                .orElseThrow(DomainException::eventNotFound);

        int maxPerOrder = Math.min(
                event.getMaxTicketsPerOrder() == null ? HARD_MAX_TICKETS_PER_ORDER : event.getMaxTicketsPerOrder(),
                HARD_MAX_TICKETS_PER_ORDER);
        if (command.quantity() < 1 || command.quantity() > maxPerOrder) {
            throw new DomainException(DomainErrorCode.VALIDATION_ERROR,
                    "Quantidade deve estar entre 1 e " + maxPerOrder + ".",
                    Map.of("maxTicketsPerOrder", maxPerOrder));
        }

        Instant now = Instant.now();
        if (event.getSalesOpensAt() != null && now.isBefore(event.getSalesOpensAt())) {
            throw new DomainException(DomainErrorCode.SALES_NOT_OPEN,
                    "As vendas ainda não abriram.",
                    Map.of("salesOpensAt", event.getSalesOpensAt().toString()));
        }

        // Per-event mutex: deterministic order avoids deadlocks between buyers.
        List<TicketLot> lots = ticketLotRepository.lockAllByEventId(event.getId());
        if (lots.isEmpty()) {
            throw new DomainException(DomainErrorCode.SOLD_OUT, "Nenhum lote ativo para o evento.");
        }
        Map<UUID, String> lotNames = new LinkedHashMap<>();
        for (TicketLot lot : lots) {
            lotNames.put(lot.getId(), lot.getName());
        }

        Optional<Order> existing = orderRepository.findByEventIdAndIdempotencyKey(
                event.getId(), command.idempotencyKey());
        if (existing.isPresent()) {
            Order order = existing.get();
            if (!sameRequest(order, command)) {
                throw new DomainException(DomainErrorCode.IDEMPOTENCY_CONFLICT,
                        "A Idempotency-Key já foi usada com outro conteúdo.");
            }
            return new ReservationResult(order, lotNames.get(order.getTicketLotId()), true);
        }

        String cpf = Cpf.normalize(command.buyerCpf());
        long pending = orderRepository.countByEventIdAndBuyerCpfAndStatus(
                event.getId(), cpf, OrderStatus.PENDING_PAYMENT);
        if (pending >= MAX_PENDING_ORDERS_PER_CPF) {
            throw new DomainException(DomainErrorCode.TOO_MANY_PENDING_ORDERS,
                    "Limite de pedidos pendentes atingido para este CPF. Pague ou aguarde a expiração.");
        }

        TicketLot activeLot = selectActiveLot(lots, now);
        if (activeLot == null) {
            throw new DomainException(DomainErrorCode.SOLD_OUT, "Todos os lotes estão esgotados.");
        }
        if (activeLot.getAvailableStock() < command.quantity()) {
            throw new DomainException(DomainErrorCode.INSUFFICIENT_STOCK,
                    "Restam " + activeLot.getAvailableStock() + " ingresso(s) no lote ativo.",
                    Map.of("availableInActiveLot", activeLot.getAvailableStock()));
        }

        Organization organization = organizationRepository.findById(event.getOrganizationId())
                .orElseThrow(DomainException::eventNotFound);

        activeLot.setAvailableStock(activeLot.getAvailableStock() - command.quantity());
        ticketLotRepository.save(activeLot);

        int subtotalCents = activeLot.getPriceCents() * command.quantity();
        FeeSnapshot snapshot = feeRuleResolver.resolve(event, organization);
        FeeCalculator.Charge charge = feeCalculator.calculate(subtotalCents, snapshot);

        Order order = new Order();
        order.setOrganizationId(event.getOrganizationId());
        order.setEventId(event.getId());
        order.setTicketLotId(activeLot.getId());
        order.setAccessToken(TokenGenerator.newToken());
        order.setIdempotencyKey(command.idempotencyKey());
        order.setBuyerName(command.buyerName().trim());
        order.setBuyerEmail(command.buyerEmail().trim().toLowerCase());
        order.setBuyerCpf(cpf);
        order.setQuantity(command.quantity());
        order.setUnitPriceCents(activeLot.getPriceCents());
        order.setSubtotalCents(charge.subtotalCents());
        order.setStatus(OrderStatus.PENDING_PAYMENT);
        order.setExpiresAt(now.plusSeconds(event.getHoldSeconds()));
        order.setFeeSource(snapshot.source());
        order.setFeeMode(snapshot.mode());
        order.setFeePercentBps(snapshot.percentBps());
        order.setFeeFixedCents(snapshot.fixedCents());
        order.setFeeMinCents(snapshot.minCents());
        order.setFeePassToBuyer(snapshot.passToBuyer());
        order.setPlatformFeeCents(charge.platformFeeCents());
        order.setTotalChargedCents(charge.totalChargedCents());
        order.setGateway(organization.getGateway());

        Order saved = orderRepository.save(order);
        return new ReservationResult(saved, activeLot.getName(), false);
    }

    private TicketLot selectActiveLot(List<TicketLot> lots, Instant now) {
        for (TicketLot lot : lots) {
            boolean notExpired = lot.getEndsAt() == null || lot.getEndsAt().isAfter(now);
            if (lot.getAvailableStock() > 0 && notExpired) {
                return lot;
            }
        }
        return null;
    }

    private boolean sameRequest(Order order, ReservationCommand command) {
        return order.getQuantity() == command.quantity()
                && order.getBuyerCpf().equals(Cpf.normalize(command.buyerCpf()))
                && order.getBuyerEmail().equalsIgnoreCase(command.buyerEmail().trim())
                && order.getBuyerName().equalsIgnoreCase(command.buyerName().trim());
    }
}

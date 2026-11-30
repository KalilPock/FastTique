package br.com.fasttique.organizer.service;

import br.com.fasttique.common.tenant.TenantGuard;
import br.com.fasttique.organizer.repository.DashboardQueryRepository;
import br.com.fasttique.sales.domain.EmailStatus;
import br.com.fasttique.sales.repository.OrderRepository;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Organizer dashboard (contracts/api-contracts.md §6.1). Every read is scoped by
 * the event of the route after {@link TenantGuard} confirms the JWT
 * {@code organization_id} owns it (T105). The response carries a stable weak
 * ETag so the 3 s polling can answer {@code 304 Not Modified}.
 */
@Service
public class DashboardService {

    private final DashboardQueryRepository queryRepository;
    private final OrderRepository orderRepository;
    private final TenantGuard tenantGuard;

    public DashboardService(DashboardQueryRepository queryRepository,
                            OrderRepository orderRepository,
                            TenantGuard tenantGuard) {
        this.queryRepository = queryRepository;
        this.orderRepository = orderRepository;
        this.tenantGuard = tenantGuard;
    }

    public DashboardEnvelope build(UUID eventId) {
        tenantGuard.requireEvent(eventId);

        DashboardQueryRepository.DashboardRow row = queryRepository.findDashboard(eventId);
        if (row == null) {
            throw br.com.fasttique.common.error.DomainException.eventNotFound();
        }
        List<Lot> lots = queryRepository.findLots(eventId).stream()
                .map(lot -> new Lot(lot.lotId(), lot.name(), lot.status(), lot.priceCents(),
                        lot.capacity(), lot.available(), lot.sold(), lot.pendingHold()))
                .toList();
        long emailFailures = orderRepository.countByEventIdAndEmailStatus(eventId, EmailStatus.FAILED);

        DashboardResponse response = new DashboardResponse(
                eventId,
                Instant.now(),
                new Revenue(row.grossCents(), row.platformFeeCents(), row.gatewayFeeCents(),
                        row.organizerNetCents(), row.paidOrders(), row.pendingOrders()),
                lots,
                new Courtesies(row.courtesiesIssued()),
                new Checkins(row.checkinsTotal(), row.checkinsPaid(), row.checkinsCourtesy()),
                new Door(row.doorSales()),
                row.totalEntries(),
                new Alerts(row.openConflicts(), row.latePayments(), emailFailures));

        return new DashboardEnvelope(response, computeEtag(response));
    }

    public boolean matches(String ifNoneMatch, String etag) {
        if (ifNoneMatch == null || ifNoneMatch.isBlank() || etag == null) {
            return false;
        }
        for (String candidate : ifNoneMatch.split(",")) {
            String normalized = candidate.trim();
            if (normalized.equals(etag) || ("W/" + etag).equals(normalized)) {
                return true;
            }
        }
        return false;
    }

    private String computeEtag(DashboardResponse response) {
        StringBuilder canonical = new StringBuilder();
        canonical.append(response.eventId()).append('|')
                .append(response.revenue().grossCents()).append('|')
                .append(response.revenue().platformFeeCents()).append('|')
                .append(response.revenue().gatewayFeeCents()).append('|')
                .append(response.revenue().organizerNetCents()).append('|')
                .append(response.revenue().paidOrders()).append('|')
                .append(response.revenue().pendingOrders()).append('|')
                .append(response.courtesies().issued()).append('|')
                .append(response.checkins().total()).append('|')
                .append(response.checkins().paid()).append('|')
                .append(response.checkins().courtesy()).append('|')
                .append(response.door().sales()).append('|')
                .append(response.totalEntries()).append('|')
                .append(response.alerts().openConflicts()).append('|')
                .append(response.alerts().latePayments()).append('|')
                .append(response.alerts().emailFailures()).append('|');
        for (Lot lot : response.lots()) {
            canonical.append(lot.lotId()).append(':')
                    .append(lot.status()).append(':')
                    .append(lot.available()).append(':')
                    .append(lot.sold()).append(':')
                    .append(lot.pendingHold()).append('|');
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return "\"" + HexFormat.of().formatHex(digest, 0, 8) + "\"";
        } catch (NoSuchAlgorithmException exception) {
            return "\"" + Integer.toHexString(canonical.toString().hashCode()) + "\"";
        }
    }

    public record DashboardEnvelope(DashboardResponse dashboard, String etag) {
    }

    public record DashboardResponse(
            UUID eventId,
            Instant generatedAt,
            Revenue revenue,
            List<Lot> lots,
            Courtesies courtesies,
            Checkins checkins,
            Door door,
            long totalEntries,
            Alerts alerts) {
    }

    public record Revenue(
            long grossCents,
            long platformFeeCents,
            long gatewayFeeCents,
            long organizerNetCents,
            long paidOrders,
            long pendingOrders) {
    }

    public record Lot(
            UUID lotId,
            String name,
            String status,
            int priceCents,
            int capacity,
            int available,
            long sold,
            long pendingHold) {
    }

    public record Courtesies(long issued) {
    }

    public record Checkins(long total, long paid, long courtesy) {
    }

    public record Door(long sales) {
    }

    public record Alerts(long openConflicts, long latePayments, long emailFailures) {
    }
}

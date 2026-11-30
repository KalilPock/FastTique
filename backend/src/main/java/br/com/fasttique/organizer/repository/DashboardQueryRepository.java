package br.com.fasttique.organizer.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Read-only access to the dashboard views {@code v_event_dashboard} and
 * {@code v_lot_sales}/{@code v_ticket_lot_status} (data-model.md §3.12). All
 * values are already aggregated in SQL; the Java service only composes the
 * response and the ETag.
 */
@Repository
public class DashboardQueryRepository {

    private final JdbcTemplate jdbcTemplate;

    public DashboardQueryRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public DashboardRow findDashboard(UUID eventId) {
        List<DashboardRow> rows = jdbcTemplate.query("""
                        select event_id, organization_id, paid_orders, pending_orders, late_payments,
                               gross_cents, platform_fee_cents, gateway_fee_cents, organizer_net_cents,
                               courtesies_issued, checkins_total, checkins_paid, checkins_courtesy,
                               door_sales, total_entries, open_conflicts
                          from v_event_dashboard
                         where event_id = ?
                        """,
                (rs, rowNum) -> new DashboardRow(
                        rs.getObject("event_id", UUID.class),
                        rs.getObject("organization_id", UUID.class),
                        rs.getLong("paid_orders"),
                        rs.getLong("pending_orders"),
                        rs.getLong("late_payments"),
                        rs.getLong("gross_cents"),
                        rs.getLong("platform_fee_cents"),
                        rs.getLong("gateway_fee_cents"),
                        rs.getLong("organizer_net_cents"),
                        rs.getLong("courtesies_issued"),
                        rs.getLong("checkins_total"),
                        rs.getLong("checkins_paid"),
                        rs.getLong("checkins_courtesy"),
                        rs.getLong("door_sales"),
                        rs.getLong("total_entries"),
                        rs.getLong("open_conflicts")),
                eventId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public List<LotRow> findLots(UUID eventId) {
        return jdbcTemplate.query("""
                        select s.ticket_lot_id, s.name, st.computed_status, s.price_cents, s.capacity,
                               s.available_stock, s.sold, s.pending_hold
                          from v_lot_sales s
                          join v_ticket_lot_status st on st.id = s.ticket_lot_id
                         where s.event_id = ?
                         order by s.sequence_order asc
                        """,
                (rs, rowNum) -> new LotRow(
                        rs.getObject("ticket_lot_id", UUID.class),
                        rs.getString("name"),
                        rs.getString("computed_status"),
                        rs.getInt("price_cents"),
                        rs.getInt("capacity"),
                        rs.getInt("available_stock"),
                        rs.getLong("sold"),
                        rs.getLong("pending_hold")),
                eventId);
    }

    public record DashboardRow(
            UUID eventId,
            UUID organizationId,
            long paidOrders,
            long pendingOrders,
            long latePayments,
            long grossCents,
            long platformFeeCents,
            long gatewayFeeCents,
            long organizerNetCents,
            long courtesiesIssued,
            long checkinsTotal,
            long checkinsPaid,
            long checkinsCourtesy,
            long doorSales,
            long totalEntries,
            long openConflicts) {
    }

    public record LotRow(
            UUID lotId,
            String name,
            String status,
            int priceCents,
            int capacity,
            int available,
            long sold,
            long pendingHold) {
    }
}

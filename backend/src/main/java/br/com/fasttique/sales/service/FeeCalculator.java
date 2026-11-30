package br.com.fasttique.sales.service;

import br.com.fasttique.sales.domain.FeeMode;
import br.com.fasttique.sales.domain.FeeSnapshot;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Computes the platform fee strictly in integer cents (Constitution Principle
 * II). {@code PERCENT}/{@code HYBRID} use half-up rounding on basis points,
 * {@code FIXED} charges a flat value and {@code min_fee_cents} is a floor. The
 * returned {@link Charge} keeps every value the order snapshot needs.
 */
@Component
public class FeeCalculator {

    public Charge calculate(int subtotalCents, FeeSnapshot snapshot) {
        if (subtotalCents < 0) {
            throw new IllegalArgumentException("subtotal não pode ser negativo");
        }
        int fee = switch (snapshot.mode()) {
            case PERCENT -> percent(subtotalCents, snapshot.percentBps());
            case FIXED -> snapshot.fixedCents();
            case HYBRID -> percent(subtotalCents, snapshot.percentBps()) + snapshot.fixedCents();
        };
        fee = Math.max(fee, snapshot.minCents());
        // The database constraint ck_order_fee_le_subtotal forbids fee > subtotal.
        fee = Math.min(fee, subtotalCents);

        int serviceFee = snapshot.passToBuyer() ? fee : 0;
        int totalCharged = subtotalCents + serviceFee;

        return new Charge(subtotalCents, fee, serviceFee, totalCharged);
    }

    private int percent(int subtotalCents, int percentBps) {
        return BigDecimal.valueOf(subtotalCents)
                .multiply(BigDecimal.valueOf(percentBps))
                .divide(BigDecimal.valueOf(10_000), 0, RoundingMode.HALF_UP)
                .intValueExact();
    }

    /**
     * @param platformFeeCents value retained by FastTique (never exposed to the buyer)
     * @param serviceFeeCents  portion passed to the buyer (0 unless {@code feePassToBuyer})
     * @param totalChargedCents Pix amount: subtotal + service fee
     */
    public record Charge(
            int subtotalCents,
            int platformFeeCents,
            int serviceFeeCents,
            int totalChargedCents) {
    }

    public static FeeSnapshot globalSnapshot() {
        return new FeeSnapshot(br.com.fasttique.sales.domain.FeeSource.GLOBAL,
                FeeMode.PERCENT, 500, 0, 0, false);
    }
}

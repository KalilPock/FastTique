package br.com.fasttique.sales;

import br.com.fasttique.sales.domain.FeeMode;
import br.com.fasttique.sales.domain.FeeSnapshot;
import br.com.fasttique.sales.domain.FeeSource;
import br.com.fasttique.sales.service.FeeCalculator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FeeCalculatorTest {

    private final FeeCalculator calculator = new FeeCalculator();

    @Test
    void fivePercentIsExactInIntegerCents() {
        FeeCalculator.Charge charge = calculator.calculate(2000, percent(500, false));

        assertEquals(2000, charge.subtotalCents());
        assertEquals(100, charge.platformFeeCents());
        assertEquals(0, charge.serviceFeeCents());
        assertEquals(2000, charge.totalChargedCents());
    }

    @Test
    void percentUsesHalfUpRounding() {
        // 1234 * 5% = 61.7 -> 62
        FeeCalculator.Charge charge = calculator.calculate(1234, percent(500, false));

        assertEquals(62, charge.platformFeeCents());
    }

    @Test
    void minimumFeeIsApplied() {
        FeeSnapshot snapshot = new FeeSnapshot(FeeSource.GLOBAL, FeeMode.PERCENT, 500, 0, 100, false);

        FeeCalculator.Charge charge = calculator.calculate(1000, snapshot);

        assertEquals(100, charge.platformFeeCents());
    }

    @Test
    void fixedModeChargesFlatValue() {
        FeeSnapshot snapshot = new FeeSnapshot(FeeSource.GLOBAL, FeeMode.FIXED, 0, 150, 0, false);

        FeeCalculator.Charge charge = calculator.calculate(1000, snapshot);

        assertEquals(150, charge.platformFeeCents());
    }

    @Test
    void hybridModeAddsPercentAndFixed() {
        FeeSnapshot snapshot = new FeeSnapshot(FeeSource.GLOBAL, FeeMode.HYBRID, 500, 50, 0, false);

        FeeCalculator.Charge charge = calculator.calculate(1000, snapshot);

        assertEquals(100, charge.platformFeeCents());
    }

    @Test
    void feeCanBePassedToBuyer() {
        FeeCalculator.Charge charge = calculator.calculate(2000, percent(500, true));

        assertEquals(100, charge.platformFeeCents());
        assertEquals(100, charge.serviceFeeCents());
        assertEquals(2100, charge.totalChargedCents());
    }

    @Test
    void feeNeverExceedsSubtotal() {
        FeeSnapshot snapshot = new FeeSnapshot(FeeSource.GLOBAL, FeeMode.FIXED, 0, 5000, 0, false);

        FeeCalculator.Charge charge = calculator.calculate(1000, snapshot);

        assertEquals(1000, charge.platformFeeCents());
        assertEquals(1000, charge.totalChargedCents());
    }

    @Test
    void organizerNetSubtractsFeeAndGatewayFee() {
        FeeCalculator.Charge charge = calculator.calculate(2000, percent(500, true));
        int gatewayFee = 20;

        int net = charge.totalChargedCents() - charge.platformFeeCents() - gatewayFee;

        assertEquals(1980, net);
    }

    private FeeSnapshot percent(int bps, boolean passToBuyer) {
        return new FeeSnapshot(FeeSource.GLOBAL, FeeMode.PERCENT, bps, 0, 0, passToBuyer);
    }
}

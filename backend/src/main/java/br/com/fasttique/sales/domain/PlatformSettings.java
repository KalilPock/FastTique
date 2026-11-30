package br.com.fasttique.sales.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Singleton global fee rule ({@code platform_settings}, data-model.md §3.1).
 * It is the last level of the {@code EVENT > ORGANIZER > GLOBAL} precedence.
 */
@Entity
@Table(name = "platform_settings")
public class PlatformSettings {

    @Id
    private Boolean id = Boolean.TRUE;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private FeeMode feeMode = FeeMode.PERCENT;

    @Column(nullable = false)
    private Integer feePercentBps = 500;

    @Column(nullable = false)
    private Integer feeFixedCents = 0;

    @Column(nullable = false)
    private Integer feeMinCents = 0;

    @Column(nullable = false)
    private boolean feePassToBuyer = false;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public Boolean getId() {
        return id;
    }

    public void setId(Boolean id) {
        this.id = id;
    }

    public FeeMode getFeeMode() {
        return feeMode;
    }

    public void setFeeMode(FeeMode feeMode) {
        this.feeMode = feeMode;
    }

    public Integer getFeePercentBps() {
        return feePercentBps;
    }

    public void setFeePercentBps(Integer feePercentBps) {
        this.feePercentBps = feePercentBps;
    }

    public Integer getFeeFixedCents() {
        return feeFixedCents;
    }

    public void setFeeFixedCents(Integer feeFixedCents) {
        this.feeFixedCents = feeFixedCents;
    }

    public Integer getFeeMinCents() {
        return feeMinCents;
    }

    public void setFeeMinCents(Integer feeMinCents) {
        this.feeMinCents = feeMinCents;
    }

    public boolean isFeePassToBuyer() {
        return feePassToBuyer;
    }

    public void setFeePassToBuyer(boolean feePassToBuyer) {
        this.feePassToBuyer = feePassToBuyer;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}

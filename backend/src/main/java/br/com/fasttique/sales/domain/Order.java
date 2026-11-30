package br.com.fasttique.sales.domain;

import br.com.fasttique.common.domain.AuditedEntity;
import br.com.fasttique.payment.port.GatewayProvider;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "orders")
public class Order extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID organizationId;

    @Column(nullable = false)
    private UUID eventId;

    @Column(nullable = false)
    private UUID ticketLotId;

    @Column(nullable = false, unique = true)
    private String accessToken;

    @Column(nullable = false)
    private UUID idempotencyKey;

    @Column(nullable = false)
    private String buyerName;

    @Column(nullable = false)
    private String buyerEmail;

    @Column(nullable = false, length = 11)
    private String buyerCpf;

    @Column(nullable = false)
    private Integer quantity;

    @Column(nullable = false)
    private Integer unitPriceCents;

    @Column(nullable = false)
    private Integer subtotalCents;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status = OrderStatus.PENDING_PAYMENT;

    @Column(nullable = false)
    private Instant expiresAt;

    private Instant paidAt;
    private Instant expiredAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private FeeSource feeSource;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private FeeMode feeMode;

    @Column(nullable = false)
    private Integer feePercentBps;

    @Column(nullable = false)
    private Integer feeFixedCents;

    @Column(nullable = false)
    private Integer feeMinCents;

    @Column(nullable = false)
    private boolean feePassToBuyer;

    @Column(nullable = false)
    private Integer platformFeeCents;

    @Column(nullable = false)
    private Integer totalChargedCents;

    private Integer gatewayFeeCents;
    private Integer organizerNetCents;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private GatewayProvider gateway;

    private String gatewayPaymentId;
    private String pixCopyPaste;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EmailStatus emailStatus = EmailStatus.NOT_SENT;

    @Column(nullable = false)
    private Short emailAttempts = 0;

    private String emailLastError;
    private Instant emailSentAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public UUID getEventId() {
        return eventId;
    }

    public void setEventId(UUID eventId) {
        this.eventId = eventId;
    }

    public UUID getTicketLotId() {
        return ticketLotId;
    }

    public void setTicketLotId(UUID ticketLotId) {
        this.ticketLotId = ticketLotId;
    }

    public String getAccessToken() {
        return accessToken;
    }

    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    public UUID getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(UUID idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    public String getBuyerName() {
        return buyerName;
    }

    public void setBuyerName(String buyerName) {
        this.buyerName = buyerName;
    }

    public String getBuyerEmail() {
        return buyerEmail;
    }

    public void setBuyerEmail(String buyerEmail) {
        this.buyerEmail = buyerEmail;
    }

    public String getBuyerCpf() {
        return buyerCpf;
    }

    public void setBuyerCpf(String buyerCpf) {
        this.buyerCpf = buyerCpf;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public Integer getUnitPriceCents() {
        return unitPriceCents;
    }

    public void setUnitPriceCents(Integer unitPriceCents) {
        this.unitPriceCents = unitPriceCents;
    }

    public Integer getSubtotalCents() {
        return subtotalCents;
    }

    public void setSubtotalCents(Integer subtotalCents) {
        this.subtotalCents = subtotalCents;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public void setStatus(OrderStatus status) {
        this.status = status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Instant getPaidAt() {
        return paidAt;
    }

    public void setPaidAt(Instant paidAt) {
        this.paidAt = paidAt;
    }

    public Instant getExpiredAt() {
        return expiredAt;
    }

    public void setExpiredAt(Instant expiredAt) {
        this.expiredAt = expiredAt;
    }

    public FeeSource getFeeSource() {
        return feeSource;
    }

    public void setFeeSource(FeeSource feeSource) {
        this.feeSource = feeSource;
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

    public Integer getPlatformFeeCents() {
        return platformFeeCents;
    }

    public void setPlatformFeeCents(Integer platformFeeCents) {
        this.platformFeeCents = platformFeeCents;
    }

    public Integer getTotalChargedCents() {
        return totalChargedCents;
    }

    public void setTotalChargedCents(Integer totalChargedCents) {
        this.totalChargedCents = totalChargedCents;
    }

    public Integer getGatewayFeeCents() {
        return gatewayFeeCents;
    }

    public void setGatewayFeeCents(Integer gatewayFeeCents) {
        this.gatewayFeeCents = gatewayFeeCents;
    }

    public Integer getOrganizerNetCents() {
        return organizerNetCents;
    }

    public void setOrganizerNetCents(Integer organizerNetCents) {
        this.organizerNetCents = organizerNetCents;
    }

    public GatewayProvider getGateway() {
        return gateway;
    }

    public void setGateway(GatewayProvider gateway) {
        this.gateway = gateway;
    }

    public String getGatewayPaymentId() {
        return gatewayPaymentId;
    }

    public void setGatewayPaymentId(String gatewayPaymentId) {
        this.gatewayPaymentId = gatewayPaymentId;
    }

    public String getPixCopyPaste() {
        return pixCopyPaste;
    }

    public void setPixCopyPaste(String pixCopyPaste) {
        this.pixCopyPaste = pixCopyPaste;
    }

    public EmailStatus getEmailStatus() {
        return emailStatus;
    }

    public void setEmailStatus(EmailStatus emailStatus) {
        this.emailStatus = emailStatus;
    }

    public Short getEmailAttempts() {
        return emailAttempts;
    }

    public void setEmailAttempts(Short emailAttempts) {
        this.emailAttempts = emailAttempts;
    }

    public String getEmailLastError() {
        return emailLastError;
    }

    public void setEmailLastError(String emailLastError) {
        this.emailLastError = emailLastError;
    }

    public Instant getEmailSentAt() {
        return emailSentAt;
    }

    public void setEmailSentAt(Instant emailSentAt) {
        this.emailSentAt = emailSentAt;
    }
}

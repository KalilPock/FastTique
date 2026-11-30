package br.com.fasttique.checkin.domain;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "checkin_attempts")
public class CheckInAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private UUID organizationId;

    @Column(nullable = false)
    private UUID eventId;

    private UUID ticketId;

    private String qrTokenPresented;

    @Column(nullable = false)
    private UUID operatorUserId;

    @Column(nullable = false)
    private String deviceId;

    @Column(nullable = false)
    private UUID clientEventId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CheckInSource source;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CheckInResult result;

    @Column(nullable = false)
    private boolean locallyValidated = false;

    @Column(nullable = false)
    private Instant scannedAt;

    @Column(nullable = false, updatable = false)
    private Instant receivedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private JsonNode detail;

    private Instant acknowledgedAt;
    private UUID acknowledgedBy;

    @PrePersist
    protected void onCreate() {
        if (receivedAt == null) {
            receivedAt = Instant.now();
        }
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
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

    public UUID getTicketId() {
        return ticketId;
    }

    public void setTicketId(UUID ticketId) {
        this.ticketId = ticketId;
    }

    public String getQrTokenPresented() {
        return qrTokenPresented;
    }

    public void setQrTokenPresented(String qrTokenPresented) {
        this.qrTokenPresented = qrTokenPresented;
    }

    public UUID getOperatorUserId() {
        return operatorUserId;
    }

    public void setOperatorUserId(UUID operatorUserId) {
        this.operatorUserId = operatorUserId;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public UUID getClientEventId() {
        return clientEventId;
    }

    public void setClientEventId(UUID clientEventId) {
        this.clientEventId = clientEventId;
    }

    public CheckInSource getSource() {
        return source;
    }

    public void setSource(CheckInSource source) {
        this.source = source;
    }

    public CheckInResult getResult() {
        return result;
    }

    public void setResult(CheckInResult result) {
        this.result = result;
    }

    public boolean isLocallyValidated() {
        return locallyValidated;
    }

    public void setLocallyValidated(boolean locallyValidated) {
        this.locallyValidated = locallyValidated;
    }

    public Instant getScannedAt() {
        return scannedAt;
    }

    public void setScannedAt(Instant scannedAt) {
        this.scannedAt = scannedAt;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public void setReceivedAt(Instant receivedAt) {
        this.receivedAt = receivedAt;
    }

    public JsonNode getDetail() {
        return detail;
    }

    public void setDetail(JsonNode detail) {
        this.detail = detail;
    }

    public Instant getAcknowledgedAt() {
        return acknowledgedAt;
    }

    public void setAcknowledgedAt(Instant acknowledgedAt) {
        this.acknowledgedAt = acknowledgedAt;
    }

    public UUID getAcknowledgedBy() {
        return acknowledgedBy;
    }

    public void setAcknowledgedBy(UUID acknowledgedBy) {
        this.acknowledgedBy = acknowledgedBy;
    }
}

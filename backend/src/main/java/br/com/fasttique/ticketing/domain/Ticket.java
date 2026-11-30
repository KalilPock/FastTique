package br.com.fasttique.ticketing.domain;

import br.com.fasttique.checkin.domain.CheckInSource;
import br.com.fasttique.common.domain.AuditedEntity;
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
@Table(name = "tickets")
public class Ticket extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID organizationId;

    @Column(nullable = false)
    private UUID eventId;

    private UUID orderId;

    @Column(nullable = false)
    private Short ticketIndex = 1;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TicketCategory category;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private IssuanceMode issuanceMode = IssuanceMode.QR;

    @Column(nullable = false)
    private String holderName;

    @Column(length = 11)
    private String holderCpf;

    private String holderEmail;

    @Column(nullable = false, unique = true)
    private String qrToken;

    private String accessToken;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TicketStatus status = TicketStatus.VALID;

    private Instant checkedInAt;
    private UUID checkedInBy;
    private String checkedInDevice;

    @Enumerated(EnumType.STRING)
    private CheckInSource checkinSource;

    private UUID issuedBy;
    private String note;
    private Instant cancelledAt;
    private String cancelReason;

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

    public UUID getOrderId() {
        return orderId;
    }

    public void setOrderId(UUID orderId) {
        this.orderId = orderId;
    }

    public Short getTicketIndex() {
        return ticketIndex;
    }

    public void setTicketIndex(Short ticketIndex) {
        this.ticketIndex = ticketIndex;
    }

    public TicketCategory getCategory() {
        return category;
    }

    public void setCategory(TicketCategory category) {
        this.category = category;
    }

    public IssuanceMode getIssuanceMode() {
        return issuanceMode;
    }

    public void setIssuanceMode(IssuanceMode issuanceMode) {
        this.issuanceMode = issuanceMode;
    }

    public String getHolderName() {
        return holderName;
    }

    public void setHolderName(String holderName) {
        this.holderName = holderName;
    }

    public String getHolderCpf() {
        return holderCpf;
    }

    public void setHolderCpf(String holderCpf) {
        this.holderCpf = holderCpf;
    }

    public String getHolderEmail() {
        return holderEmail;
    }

    public void setHolderEmail(String holderEmail) {
        this.holderEmail = holderEmail;
    }

    public String getQrToken() {
        return qrToken;
    }

    public void setQrToken(String qrToken) {
        this.qrToken = qrToken;
    }

    public String getAccessToken() {
        return accessToken;
    }

    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    public TicketStatus getStatus() {
        return status;
    }

    public void setStatus(TicketStatus status) {
        this.status = status;
    }

    public Instant getCheckedInAt() {
        return checkedInAt;
    }

    public void setCheckedInAt(Instant checkedInAt) {
        this.checkedInAt = checkedInAt;
    }

    public UUID getCheckedInBy() {
        return checkedInBy;
    }

    public void setCheckedInBy(UUID checkedInBy) {
        this.checkedInBy = checkedInBy;
    }

    public String getCheckedInDevice() {
        return checkedInDevice;
    }

    public void setCheckedInDevice(String checkedInDevice) {
        this.checkedInDevice = checkedInDevice;
    }

    public CheckInSource getCheckinSource() {
        return checkinSource;
    }

    public void setCheckinSource(CheckInSource checkinSource) {
        this.checkinSource = checkinSource;
    }

    public UUID getIssuedBy() {
        return issuedBy;
    }

    public void setIssuedBy(UUID issuedBy) {
        this.issuedBy = issuedBy;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public void setCancelledAt(Instant cancelledAt) {
        this.cancelledAt = cancelledAt;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public void setCancelReason(String cancelReason) {
        this.cancelReason = cancelReason;
    }
}

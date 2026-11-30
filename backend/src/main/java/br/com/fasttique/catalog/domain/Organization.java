package br.com.fasttique.catalog.domain;

import br.com.fasttique.common.domain.AuditedEntity;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.sales.domain.FeeMode;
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
@Table(name = "organizations")
public class Organization extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String name;

    private String legalName;

    @Enumerated(EnumType.STRING)
    private DocumentType documentType;

    private String documentNumber;

    @Column(nullable = false)
    private String contactEmail;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private GatewayProvider gateway = GatewayProvider.MERCADO_PAGO;

    private String gatewayAccountId;

    private byte[] gatewayCredentialsEnc;

    private Instant gatewayOnboardedAt;

    @Enumerated(EnumType.STRING)
    private FeeMode feeMode;

    private Integer feePercentBps;
    private Integer feeFixedCents;
    private Integer feeMinCents;
    private Boolean feePassToBuyer;

    @Column(nullable = false)
    private boolean active = true;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getLegalName() {
        return legalName;
    }

    public void setLegalName(String legalName) {
        this.legalName = legalName;
    }

    public DocumentType getDocumentType() {
        return documentType;
    }

    public void setDocumentType(DocumentType documentType) {
        this.documentType = documentType;
    }

    public String getDocumentNumber() {
        return documentNumber;
    }

    public void setDocumentNumber(String documentNumber) {
        this.documentNumber = documentNumber;
    }

    public String getContactEmail() {
        return contactEmail;
    }

    public void setContactEmail(String contactEmail) {
        this.contactEmail = contactEmail;
    }

    public GatewayProvider getGateway() {
        return gateway;
    }

    public void setGateway(GatewayProvider gateway) {
        this.gateway = gateway;
    }

    public String getGatewayAccountId() {
        return gatewayAccountId;
    }

    public void setGatewayAccountId(String gatewayAccountId) {
        this.gatewayAccountId = gatewayAccountId;
    }

    public byte[] getGatewayCredentialsEnc() {
        return gatewayCredentialsEnc;
    }

    public void setGatewayCredentialsEnc(byte[] gatewayCredentialsEnc) {
        this.gatewayCredentialsEnc = gatewayCredentialsEnc;
    }

    public Instant getGatewayOnboardedAt() {
        return gatewayOnboardedAt;
    }

    public void setGatewayOnboardedAt(Instant gatewayOnboardedAt) {
        this.gatewayOnboardedAt = gatewayOnboardedAt;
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

    public Boolean getFeePassToBuyer() {
        return feePassToBuyer;
    }

    public void setFeePassToBuyer(Boolean feePassToBuyer) {
        this.feePassToBuyer = feePassToBuyer;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }
}

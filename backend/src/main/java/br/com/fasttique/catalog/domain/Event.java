package br.com.fasttique.catalog.domain;

import br.com.fasttique.common.domain.AuditedEntity;
import br.com.fasttique.sales.domain.FeeMode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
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
@Table(name = "events")
public class Event extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID organizationId;

    @Column(nullable = false, unique = true)
    private String slug;

    @Column(nullable = false)
    private String title;

    private String description;
    private String bannerUrl;

    @Column(nullable = false)
    private String venueName;

    private String venueAddress;
    private String city;

    @Column(nullable = false)
    private Instant startsAt;

    private Instant doorsOpenAt;

    @Column(nullable = false)
    private String timezone = "America/Sao_Paulo";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private JsonNode lineup;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EventStatus status = EventStatus.DRAFT;

    private Instant salesOpensAt;

    @Column(nullable = false)
    private Short maxTicketsPerOrder = 6;

    @Column(nullable = false)
    private Integer holdSeconds = 600;

    @Enumerated(EnumType.STRING)
    private FeeMode feeMode;

    private Integer feePercentBps;
    private Integer feeFixedCents;
    private Integer feeMinCents;
    private Boolean feePassToBuyer;

    @PrePersist
    protected void ensureLineup() {
        if (lineup == null) {
            lineup = JsonNodeFactory.instance.arrayNode();
        }
    }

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

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = slug;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getBannerUrl() {
        return bannerUrl;
    }

    public void setBannerUrl(String bannerUrl) {
        this.bannerUrl = bannerUrl;
    }

    public String getVenueName() {
        return venueName;
    }

    public void setVenueName(String venueName) {
        this.venueName = venueName;
    }

    public String getVenueAddress() {
        return venueAddress;
    }

    public void setVenueAddress(String venueAddress) {
        this.venueAddress = venueAddress;
    }

    public String getCity() {
        return city;
    }

    public void setCity(String city) {
        this.city = city;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public void setStartsAt(Instant startsAt) {
        this.startsAt = startsAt;
    }

    public Instant getDoorsOpenAt() {
        return doorsOpenAt;
    }

    public void setDoorsOpenAt(Instant doorsOpenAt) {
        this.doorsOpenAt = doorsOpenAt;
    }

    public String getTimezone() {
        return timezone;
    }

    public void setTimezone(String timezone) {
        this.timezone = timezone;
    }

    public JsonNode getLineup() {
        return lineup;
    }

    public void setLineup(JsonNode lineup) {
        this.lineup = lineup;
    }

    public EventStatus getStatus() {
        return status;
    }

    public void setStatus(EventStatus status) {
        this.status = status;
    }

    public Instant getSalesOpensAt() {
        return salesOpensAt;
    }

    public void setSalesOpensAt(Instant salesOpensAt) {
        this.salesOpensAt = salesOpensAt;
    }

    public Short getMaxTicketsPerOrder() {
        return maxTicketsPerOrder;
    }

    public void setMaxTicketsPerOrder(Short maxTicketsPerOrder) {
        this.maxTicketsPerOrder = maxTicketsPerOrder;
    }

    public Integer getHoldSeconds() {
        return holdSeconds;
    }

    public void setHoldSeconds(Integer holdSeconds) {
        this.holdSeconds = holdSeconds;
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
}

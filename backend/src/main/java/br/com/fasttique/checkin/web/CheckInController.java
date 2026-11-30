package br.com.fasttique.checkin.web;

import br.com.fasttique.checkin.service.CheckInService;
import br.com.fasttique.checkin.service.CheckInTotalsService;
import br.com.fasttique.checkin.service.DoorSaleService;
import br.com.fasttique.checkin.service.OfflineSyncService;
import br.com.fasttique.checkin.service.SnapshotService;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.common.tenant.TenantGuard;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Door PWA API (contracts/api-contracts.md §7). Business outcomes (already used,
 * cancelled, conflicts) travel in HTTP 200 with a {@code result}/{@code outcome}
 * field so the client can distinguish a denied entry from a network failure.
 */
@RestController
@RequestMapping("/api/v1/checkin/events/{eventId}")
public class CheckInController {

    private final SnapshotService snapshotService;
    private final CheckInService checkInService;
    private final DoorSaleService doorSaleService;
    private final OfflineSyncService offlineSyncService;
    private final CheckInTotalsService totalsService;
    private final TenantGuard tenantGuard;

    public CheckInController(SnapshotService snapshotService,
                             CheckInService checkInService,
                             DoorSaleService doorSaleService,
                             OfflineSyncService offlineSyncService,
                             CheckInTotalsService totalsService,
                             TenantGuard tenantGuard) {
        this.snapshotService = snapshotService;
        this.checkInService = checkInService;
        this.doorSaleService = doorSaleService;
        this.offlineSyncService = offlineSyncService;
        this.totalsService = totalsService;
        this.tenantGuard = tenantGuard;
    }

    @GetMapping("/snapshot")
    public ResponseEntity<SnapshotService.Snapshot> snapshot(
            @PathVariable UUID eventId,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        SnapshotService.SnapshotEnvelope envelope = snapshotService.build(eventId);
        if (snapshotService.matches(ifNoneMatch, envelope.etag())) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .header(HttpHeaders.ETAG, envelope.etag())
                    .cacheControl(CacheControl.noStore())
                    .build();
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.ETAG, envelope.etag())
                .cacheControl(CacheControl.noStore())
                .body(envelope.snapshot());
    }

    @PostMapping("/scans")
    public ResponseEntity<ScanResponse> scan(@PathVariable UUID eventId,
                                             @Valid @RequestBody ScanRequest request) {
        CheckInService.ScanOutcome outcome = checkInService.scan(
                eventId, currentUserId(), request.deviceId(), request.clientEventId(), request.qrToken());
        return noStore(ScanResponse.from(outcome, totalsService.totals(eventId)));
    }

    @GetMapping("/search")
    public ResponseEntity<SearchResponse> search(@PathVariable UUID eventId,
                                                 @RequestParam(value = "q", required = false) String q) {
        return noStore(new SearchResponse(checkInService.search(eventId, q)));
    }

    @PostMapping("/tickets/{ticketId}/check-in")
    public ResponseEntity<ScanResponse> manualCheckIn(@PathVariable UUID eventId,
                                                      @PathVariable UUID ticketId,
                                                      @Valid @RequestBody ManualCheckInRequest request) {
        CheckInService.ScanOutcome outcome = checkInService.manualCheckIn(
                eventId, currentUserId(), request.deviceId(), request.clientEventId(), ticketId);
        return noStore(ScanResponse.from(outcome, totalsService.totals(eventId)));
    }

    @PostMapping("/door-sales")
    public ResponseEntity<DoorSaleResponse> doorSale(@PathVariable UUID eventId,
                                                     @Valid @RequestBody DoorSaleRequest request) {
        DoorSaleService.DoorSaleOutcome outcome = doorSaleService.apply(
                eventId, currentUserId(), request.deviceId(), request.clientEventId(),
                request.delta(), Instant.now());
        return noStore(new DoorSaleResponse(outcome.applied(), outcome.totals(), outcome.replayed()));
    }

    @GetMapping("/totals")
    public ResponseEntity<TotalsResponse> totals(@PathVariable UUID eventId) {
        tenantGuard.requireEvent(eventId);
        CheckInTotalsService.Totals totals = totalsService.totals(eventId);
        return noStore(new TotalsResponse(totals.checkedInTickets(), totals.doorSales(),
                totals.totalEntries(), totalsService.checkedInByCategory(eventId)));
    }

    @PostMapping("/sync")
    public ResponseEntity<OfflineSyncService.SyncOutcome> sync(@PathVariable UUID eventId,
                                                               @Valid @RequestBody SyncRequest request) {
        List<OfflineSyncService.SyncItem> items = request.items().stream()
                .map(item -> new OfflineSyncService.SyncItem(
                        item.type(), item.clientEventId(), item.qrToken(), item.ticketId(),
                        item.delta(), item.scannedAt(), item.locallyValidated()))
                .toList();
        return noStore(offlineSyncService.sync(eventId, currentUserId(), request.deviceId(), items));
    }

    private UUID currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            return UUID.fromString(jwt.getToken().getSubject());
        }
        throw new DomainException(DomainErrorCode.UNAUTHENTICATED, "Sessão inválida.");
    }

    private <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    public record ScanRequest(
            @NotBlank String qrToken,
            @NotBlank String deviceId,
            @NotNull UUID clientEventId) {
    }

    public record ManualCheckInRequest(
            @NotBlank String deviceId,
            @NotNull UUID clientEventId) {
    }

    public record DoorSaleRequest(
            @NotNull Integer delta,
            @NotBlank String deviceId,
            @NotNull UUID clientEventId) {
    }

    public record SyncItemRequest(
            @NotBlank String type,
            @NotNull UUID clientEventId,
            String qrToken,
            UUID ticketId,
            Integer delta,
            Instant scannedAt,
            Boolean locallyValidated) {
    }

    public record SyncRequest(
            @NotBlank String deviceId,
            String snapshotVersion,
            @NotNull List<@Valid SyncItemRequest> items) {
    }

    public record ScanResponse(
            String result,
            CheckInService.TicketView ticket,
            CheckInService.FirstCheckIn firstCheckIn,
            CheckInTotalsService.Totals totals,
            boolean replayed) {

        static ScanResponse from(CheckInService.ScanOutcome outcome, CheckInTotalsService.Totals totals) {
            return new ScanResponse(outcome.result(), outcome.ticket(), outcome.firstCheckIn(),
                    totals, outcome.replayed());
        }
    }

    public record SearchResponse(List<CheckInService.SearchItem> items) {
    }

    public record DoorSaleResponse(boolean applied, CheckInTotalsService.Totals totals, boolean replayed) {
    }

    public record TotalsResponse(
            long checkedInTickets,
            long doorSales,
            long totalEntries,
            Map<String, Long> checkedInByCategory) {
    }
}

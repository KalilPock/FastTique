package br.com.fasttique.catalog.web;

import br.com.fasttique.catalog.service.PublicEventService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * Public event endpoint (contracts/api-contracts.md §3.1).
 */
@RestController
@RequestMapping("/api/v1/public/events")
public class PublicEventController {

    private final PublicEventService publicEventService;

    public PublicEventController(PublicEventService publicEventService) {
        this.publicEventService = publicEventService;
    }

    @GetMapping("/{slug}")
    public ResponseEntity<PublicEventService.PublicEventResponse> get(@PathVariable String slug) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofSeconds(5))
                        .sMaxAge(Duration.ofSeconds(5))
                        .staleWhileRevalidate(Duration.ofSeconds(10))
                        .cachePublic())
                .body(publicEventService.findBySlug(slug));
    }
}

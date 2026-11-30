package br.com.fasttique.sales;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.sales.domain.FeeMode;
import br.com.fasttique.sales.domain.FeeRule;
import br.com.fasttique.sales.domain.FeeSnapshot;
import br.com.fasttique.sales.domain.FeeSource;
import br.com.fasttique.sales.domain.PlatformSettings;
import br.com.fasttique.sales.repository.PlatformSettingsRepository;
import br.com.fasttique.sales.service.FeeRuleResolver;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FeeRulePrecedenceTest {

    private final PlatformSettingsRepository settingsRepository = mock(PlatformSettingsRepository.class);
    private final FeeRuleResolver resolver = new FeeRuleResolver(settingsRepository);

    @Test
    void eventRuleWinsOverOrganizerAndGlobal() {
        Event event = eventWithRule(FeeMode.PERCENT, 700);
        Organization organization = organizationWithRule(FeeMode.FIXED, 900);

        FeeSnapshot snapshot = resolver.resolve(event, organization);

        assertEquals(FeeSource.EVENT, snapshot.source());
        assertEquals(700, snapshot.percentBps());
    }

    @Test
    void organizerRuleWinsWhenEventIsIncomplete() {
        Event event = new Event();
        event.setFeeMode(FeeMode.PERCENT);
        Organization organization = organizationWithRule(FeeMode.PERCENT, 800);

        FeeSnapshot snapshot = resolver.resolve(event, organization);

        assertEquals(FeeSource.ORGANIZER, snapshot.source());
        assertEquals(800, snapshot.percentBps());
    }

    @Test
    void globalSettingsAreTheFallback() {
        PlatformSettings settings = new PlatformSettings();
        settings.setFeeMode(FeeMode.PERCENT);
        settings.setFeePercentBps(650);
        settings.setFeeFixedCents(0);
        settings.setFeeMinCents(100);
        settings.setFeePassToBuyer(true);
        when(settingsRepository.findById(Boolean.TRUE)).thenReturn(Optional.of(settings));

        FeeSnapshot snapshot = resolver.resolve(new Event(), new Organization());

        assertEquals(FeeSource.GLOBAL, snapshot.source());
        assertEquals(650, snapshot.percentBps());
        assertEquals(100, snapshot.minCents());
        assertEquals(true, snapshot.passToBuyer());
    }

    @Test
    void hardCodedFivePercentWhenNoSettingsRowExists() {
        when(settingsRepository.findById(Boolean.TRUE)).thenReturn(Optional.empty());

        FeeSnapshot snapshot = resolver.resolve(new Event(), new Organization());

        assertEquals(FeeSource.GLOBAL, snapshot.source());
        assertEquals(500, snapshot.percentBps());
        assertEquals(0, snapshot.minCents());
        assertEquals(false, snapshot.passToBuyer());
    }

    @Test
    void resolvedSnapshotIsImmutableAndExposesRule() {
        FeeSnapshot snapshot = resolver.resolve(eventWithRule(FeeMode.HYBRID, 400), new Organization());

        FeeRule rule = snapshot.asRule();

        assertEquals(FeeMode.HYBRID, rule.mode());
        assertEquals(400, rule.percentBps());
        assertEquals(FeeSource.EVENT, snapshot.source());
    }

    private Event eventWithRule(FeeMode mode, int bps) {
        Event event = new Event();
        event.setFeeMode(mode);
        event.setFeePercentBps(bps);
        event.setFeeFixedCents(0);
        event.setFeeMinCents(0);
        event.setFeePassToBuyer(false);
        return event;
    }

    private Organization organizationWithRule(FeeMode mode, int bps) {
        Organization organization = new Organization();
        organization.setFeeMode(mode);
        organization.setFeePercentBps(bps);
        organization.setFeeFixedCents(0);
        organization.setFeeMinCents(0);
        organization.setFeePassToBuyer(false);
        return organization;
    }
}

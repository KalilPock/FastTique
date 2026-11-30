package br.com.fasttique.sales.service;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.sales.domain.FeeRule;
import br.com.fasttique.sales.domain.FeeSnapshot;
import br.com.fasttique.sales.domain.FeeSource;
import br.com.fasttique.sales.domain.PlatformSettings;
import br.com.fasttique.sales.repository.PlatformSettingsRepository;
import org.springframework.stereotype.Component;

/**
 * Resolves the fee rule by precedence {@code EVENT > ORGANIZER > GLOBAL 5%}
 * (Constitution Principle II). The result is frozen on the order as an
 * immutable snapshot.
 */
@Component
public class FeeRuleResolver {

    private final PlatformSettingsRepository platformSettingsRepository;

    public FeeRuleResolver(PlatformSettingsRepository platformSettingsRepository) {
        this.platformSettingsRepository = platformSettingsRepository;
    }

    public FeeSnapshot resolve(Event event, Organization organization) {
        if (hasCompleteRule(event.getFeeMode(), event.getFeePercentBps(),
                event.getFeeFixedCents(), event.getFeeMinCents(), event.getFeePassToBuyer())) {
            return snapshot(FeeSource.EVENT, event.getFeeMode(),
                    event.getFeePercentBps(), event.getFeeFixedCents(),
                    event.getFeeMinCents(), event.getFeePassToBuyer());
        }

        if (hasCompleteRule(organization.getFeeMode(), organization.getFeePercentBps(),
                organization.getFeeFixedCents(), organization.getFeeMinCents(),
                organization.getFeePassToBuyer())) {
            return snapshot(FeeSource.ORGANIZER, organization.getFeeMode(),
                    organization.getFeePercentBps(), organization.getFeeFixedCents(),
                    organization.getFeeMinCents(), organization.getFeePassToBuyer());
        }

        PlatformSettings settings = platformSettingsRepository.findById(Boolean.TRUE)
                .orElse(null);
        if (settings == null) {
            return FeeCalculator.globalSnapshot();
        }
        return snapshot(FeeSource.GLOBAL, settings.getFeeMode(),
                settings.getFeePercentBps(), settings.getFeeFixedCents(),
                settings.getFeeMinCents(), settings.isFeePassToBuyer());
    }

    public FeeRule resolveRule(Event event, Organization organization) {
        return resolve(event, organization).asRule();
    }

    private boolean hasCompleteRule(Object mode, Integer percent, Integer fixed,
                                    Integer min, Boolean passToBuyer) {
        return mode != null && percent != null && fixed != null && min != null && passToBuyer != null;
    }

    private FeeSnapshot snapshot(FeeSource source, br.com.fasttique.sales.domain.FeeMode mode,
                                 int percentBps, int fixedCents, int minCents, boolean passToBuyer) {
        return new FeeSnapshot(source, mode, percentBps, fixedCents, minCents, passToBuyer);
    }
}

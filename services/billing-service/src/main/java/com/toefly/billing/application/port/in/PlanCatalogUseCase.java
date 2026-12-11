package com.toefly.billing.application.port.in;

import com.toefly.billing.domain.plan.PlanTier;
import com.toefly.billing.domain.plan.PlanTierCode;
import com.toefly.billing.domain.subscription.PaymentProviderCode;
import java.util.List;
import java.util.Map;

public interface PlanCatalogUseCase {

    Catalog catalog();

    /**
     * @param appStoreProducts the StoreKit product of each tier sold in the App Store (AC-27.04.1)
     */
    record Catalog(List<PlanTier> tiers, List<ProviderOption> providers, Map<PlanTierCode, String> appStoreProducts) {

        public Catalog {
            tiers = List.copyOf(tiers);
            providers = List.copyOf(providers);
            appStoreProducts = Map.copyOf(appStoreProducts);
        }
    }

    record ProviderOption(PaymentProviderCode code, boolean testMode) {}
}

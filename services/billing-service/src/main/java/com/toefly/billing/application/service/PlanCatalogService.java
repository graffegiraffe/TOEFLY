package com.toefly.billing.application.service;

import com.toefly.billing.application.port.in.PlanCatalogUseCase;
import com.toefly.billing.application.port.out.PlanTierRepository;
import com.toefly.billing.domain.plan.PlanTierCode;
import com.toefly.billing.domain.subscription.PaymentProviderCode;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * AC-27.01.1, AC-27.01.3, AC-27.08.3: prices and rights from PlanTier; web providers and their mode; the StoreKit
 * product of each tier sold in the App Store (AC-27.04.1).
 */
@Service
public class PlanCatalogService implements PlanCatalogUseCase {

    private final PlanTierRepository tiers;
    private final PaymentProviders providers;
    private final BillingPolicy policy;

    public PlanCatalogService(PlanTierRepository tiers, PaymentProviders providers, BillingPolicy policy) {
        this.tiers = tiers;
        this.providers = providers;
        this.policy = policy;
    }

    @Override
    public Catalog catalog() {
        return new Catalog(
                tiers.findAll(),
                policy.webProviders().stream()
                        .flatMap(code -> providers.find(code).stream())
                        .map(provider -> new ProviderOption(provider.code(), provider.testMode()))
                        .toList(),
                appStoreProducts());
    }

    /**
     * The same map the App Store transactions are checked with, turned around; the first product id wins. Without the
     * APP_STORE provider nothing is sold in the app (docs/05 §6.12 note 6).
     */
    private Map<PlanTierCode, String> appStoreProducts() {
        Map<PlanTierCode, String> products = new TreeMap<>();
        if (providers.find(PaymentProviderCode.APP_STORE).isEmpty()) {
            return products;
        }
        new TreeMap<>(policy.appStoreProducts()).forEach((product, tier) -> products.putIfAbsent(tier, product));
        return products;
    }
}

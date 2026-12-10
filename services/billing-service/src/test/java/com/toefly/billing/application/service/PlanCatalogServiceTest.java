package com.toefly.billing.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.billing.application.port.out.PaymentProvider;
import com.toefly.billing.domain.plan.PlanTierCode;
import com.toefly.billing.domain.saga.RetryPolicy;
import com.toefly.billing.domain.subscription.PaymentProviderCode;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PlanCatalogServiceTest {

    final BillingPolicy policy = new BillingPolicy(
            Duration.ofDays(7),
            Duration.ofHours(48),
            Duration.ofDays(7),
            Duration.ofDays(365),
            Duration.ofHours(1),
            new RetryPolicy(5, Duration.ofSeconds(1), Duration.ofMinutes(1)),
            List.of("http://app.toefly.localhost:5173/billing"),
            List.of(PaymentProviderCode.STRIPE),
            Map.of("app.toefly.pro.monthly", PlanTierCode.STUDENT_PRO),
            "pepper");

    PlanCatalogService catalog(PaymentProviderCode... enabled) {
        List<PaymentProvider> providers =
                Arrays.stream(enabled).<PaymentProvider>map(Fakes.Provider::new).toList();
        return new PlanCatalogService(new Fakes.Tiers(), new PaymentProviders(providers), policy);
    }

    @Test
    @DisplayName("AC-27.04.1: with APP_STORE on, Student Pro names its StoreKit product")
    void productsWithAppStore() {
        assertThat(catalog(PaymentProviderCode.STRIPE, PaymentProviderCode.APP_STORE)
                        .catalog()
                        .appStoreProducts())
                .containsExactly(Map.entry(PlanTierCode.STUDENT_PRO, "app.toefly.pro.monthly"));
    }

    @Test
    @DisplayName("AC-27.04.1: with APP_STORE off no tier is sold in the app, so iOS shows no purchase")
    void noProductsWithoutAppStore() {
        assertThat(catalog(PaymentProviderCode.STRIPE).catalog().appStoreProducts())
                .isEmpty();
    }
}

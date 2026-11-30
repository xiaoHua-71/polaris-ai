package com.xiaohua.polaris.observability;

import java.math.BigDecimal;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PricingPropertiesTests {

    @Test
    void estimatesCostFromConfiguredPrice() {
        PricingProperties pricing = pricing("deepseek-chat", "0.002", "0.008");

        BigDecimal cost = pricing.estimate("deepseek-chat", 1000, 500);

        assertThat(cost).isEqualByComparingTo("0.006000");
    }

    @Test
    void returnsNullForUnknownModel() {
        PricingProperties pricing = pricing("deepseek-chat", "0.002", "0.008");

        assertThat(pricing.estimate("unknown", 1000, 500)).isNull();
    }

    @Test
    void treatsNullTokensAsZero() {
        PricingProperties pricing = pricing("deepseek-chat", "0.002", "0.008");

        assertThat(pricing.estimate("deepseek-chat", null, null)).isEqualByComparingTo("0.000000");
    }

    private static PricingProperties pricing(String model, String input, String output) {
        PricingProperties.ModelPrice price = new PricingProperties.ModelPrice();
        price.setInputPer1k(new BigDecimal(input));
        price.setOutputPer1k(new BigDecimal(output));
        PricingProperties pricing = new PricingProperties();
        pricing.setModels(Map.of(model, price));
        return pricing;
    }
}

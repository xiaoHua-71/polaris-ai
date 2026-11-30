package com.xiaohua.polaris.observability;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "polaris.pricing")
public class PricingProperties {

    private String currency = "CNY";

    private Map<String, ModelPrice> models = new LinkedHashMap<>();

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public Map<String, ModelPrice> getModels() {
        return models;
    }

    public void setModels(Map<String, ModelPrice> models) {
        this.models = models;
    }

    public BigDecimal estimate(String model, Integer promptTokens, Integer completionTokens) {
        ModelPrice price = models.get(model);
        if (price == null || price.getInputPer1k() == null || price.getOutputPer1k() == null) {
            return null;
        }
        BigDecimal input = perThousand(promptTokens).multiply(price.getInputPer1k());
        BigDecimal output = perThousand(completionTokens).multiply(price.getOutputPer1k());
        return input.add(output).setScale(6, RoundingMode.HALF_UP);
    }

    private static BigDecimal perThousand(Integer tokens) {
        int value = tokens == null ? 0 : Math.max(0, tokens);
        return BigDecimal.valueOf(value).divide(BigDecimal.valueOf(1000), 8, RoundingMode.HALF_UP);
    }

    public static class ModelPrice {

        private BigDecimal inputPer1k;

        private BigDecimal outputPer1k;

        public BigDecimal getInputPer1k() {
            return inputPer1k;
        }

        public void setInputPer1k(BigDecimal inputPer1k) {
            this.inputPer1k = inputPer1k;
        }

        public BigDecimal getOutputPer1k() {
            return outputPer1k;
        }

        public void setOutputPer1k(BigDecimal outputPer1k) {
            this.outputPer1k = outputPer1k;
        }
    }
}

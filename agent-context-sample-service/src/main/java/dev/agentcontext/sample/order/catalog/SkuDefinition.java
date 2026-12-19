package dev.agentcontext.sample.order.catalog;

import dev.agentcontext.sample.order.domain.Money;

public record SkuDefinition(String sku, String name, Money unitPrice, int weightGrams, boolean hazardous) {
}

package dev.agentcontext.sample.order.domain;

public record LineItem(String sku, int quantity) {
    public LineItem {
        if (sku == null || sku.isBlank()) {
            throw new IllegalArgumentException("sku is required");
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
        sku = sku.trim().toUpperCase();
    }
}

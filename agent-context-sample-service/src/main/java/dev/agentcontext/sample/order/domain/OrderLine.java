package dev.agentcontext.sample.order.domain;

public record OrderLine(
        String sku,
        int quantity,
        Money unitPrice,
        Money lineTotal,
        Money discount,
        Money tax
) {
    public Money extended() {
        return unitPrice.timesBasisPoints(10_000L).plus(Money.zero(unitPrice.currency()));
    }
}

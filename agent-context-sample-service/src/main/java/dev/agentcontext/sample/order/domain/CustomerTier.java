package dev.agentcontext.sample.order.domain;

public enum CustomerTier {
    STANDARD(0, 50_000),
    SILVER(250, 150_000),
    GOLD(500, 500_000),
    ENTERPRISE(800, 5_000_000);

    private final int discountBasisPoints;
    private final long paymentLimitCents;

    CustomerTier(int discountBasisPoints, long paymentLimitCents) {
        this.discountBasisPoints = discountBasisPoints;
        this.paymentLimitCents = paymentLimitCents;
    }

    public int discountBasisPoints() {
        return discountBasisPoints;
    }

    public long paymentLimitCents() {
        return paymentLimitCents;
    }
}

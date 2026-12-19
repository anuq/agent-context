package dev.agentcontext.sample.order.domain;

public record Money(long cents, String currency) {
    public Money {
        if (cents < 0) {
            throw new IllegalArgumentException("negative amount: " + cents);
        }
        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("currency is required");
        }
        currency = currency.trim().toUpperCase();
    }

    public static Money zero(String currency) {
        return new Money(0, currency);
    }

    public static Money of(long cents, String currency) {
        return new Money(cents, currency);
    }

    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(Math.addExact(cents, other.cents), currency);
    }

    public Money minus(Money other) {
        requireSameCurrency(other);
        if (other.cents > cents) {
            throw new IllegalArgumentException("subtraction underflow");
        }
        return new Money(cents - other.cents, currency);
    }

    public Money timesBasisPoints(long basisPoints) {
        if (basisPoints < 0) {
            throw new IllegalArgumentException("negative basis points");
        }
        return new Money(cents * basisPoints / 10_000L, currency);
    }

    public boolean isZero() {
        return cents == 0;
    }

    private void requireSameCurrency(Money other) {
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException("currency mismatch: " + currency + " vs " + other.currency);
        }
    }
}

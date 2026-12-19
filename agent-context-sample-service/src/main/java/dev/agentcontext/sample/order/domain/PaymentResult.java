package dev.agentcontext.sample.order.domain;

public record PaymentResult(PaymentStatus status, String reference, String reason) {
    public boolean authorized() {
        return status == PaymentStatus.AUTHORIZED || status == PaymentStatus.DUPLICATE;
    }
}

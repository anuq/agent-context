package dev.agentcontext.sample.order.domain;

import java.util.List;

public final class Order {
    private final String id;
    private final String idempotencyKey;
    private final CustomerSnapshot customer;
    private final List<OrderLine> lines;
    private final String shipToRegion;
    private final Money subtotal;
    private final Money discount;
    private final Money tax;
    private final Money shipping;
    private final Money total;
    private OrderStatus status;
    private String paymentReference;

    public Order(
            String id,
            String idempotencyKey,
            CustomerSnapshot customer,
            List<OrderLine> lines,
            String shipToRegion,
            Money subtotal,
            Money discount,
            Money tax,
            Money shipping,
            Money total
    ) {
        this.id = id;
        this.idempotencyKey = idempotencyKey;
        this.customer = customer;
        this.lines = List.copyOf(lines);
        this.shipToRegion = shipToRegion;
        this.subtotal = subtotal;
        this.discount = discount;
        this.tax = tax;
        this.shipping = shipping;
        this.total = total;
        this.status = OrderStatus.PRICED;
    }

    public String id() {
        return id;
    }

    public String idempotencyKey() {
        return idempotencyKey;
    }

    public CustomerSnapshot customer() {
        return customer;
    }

    public List<OrderLine> lines() {
        return lines;
    }

    public String shipToRegion() {
        return shipToRegion;
    }

    public Money subtotal() {
        return subtotal;
    }

    public Money discount() {
        return discount;
    }

    public Money tax() {
        return tax;
    }

    public Money shipping() {
        return shipping;
    }

    public Money total() {
        return total;
    }

    public OrderStatus status() {
        return status;
    }

    public String paymentReference() {
        return paymentReference;
    }

    public void markReserved() {
        requireStatus(OrderStatus.PRICED);
        status = OrderStatus.RESERVED;
    }

    public void markAuthorized(String reference) {
        requireStatus(OrderStatus.RESERVED);
        paymentReference = reference;
        status = OrderStatus.AUTHORIZED;
    }

    public void markPaid() {
        requireStatus(OrderStatus.AUTHORIZED);
        status = OrderStatus.PAID;
    }

    public void markFailed() {
        if (status == OrderStatus.PAID || status == OrderStatus.CANCELLED) {
            throw new OrderException("invalid-transition", "cannot fail order in status " + status);
        }
        status = OrderStatus.FAILED;
    }

    public void markCancelled() {
        if (status == OrderStatus.PAID) {
            throw new OrderException("already-paid", "paid orders are cancelled through a refund, not here");
        }
        status = OrderStatus.CANCELLED;
    }

    private void requireStatus(OrderStatus expected) {
        if (status != expected) {
            throw new OrderException("invalid-transition", "expected " + expected + " but was " + status);
        }
    }
}

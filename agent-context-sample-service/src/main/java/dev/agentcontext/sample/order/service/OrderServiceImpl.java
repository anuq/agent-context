package dev.agentcontext.sample.order.service;

import dev.agentcontext.sample.order.domain.CustomerSnapshot;
import dev.agentcontext.sample.order.domain.LineItem;
import dev.agentcontext.sample.order.domain.Order;
import dev.agentcontext.sample.order.domain.OrderException;
import dev.agentcontext.sample.order.domain.OrderReceipt;
import dev.agentcontext.sample.order.domain.OrderStatus;
import dev.agentcontext.sample.order.domain.PaymentRequest;
import dev.agentcontext.sample.order.domain.PaymentResult;
import dev.agentcontext.sample.order.domain.PlaceOrderCommand;
import dev.agentcontext.sample.order.domain.PriceQuote;
import dev.agentcontext.sample.order.domain.Reservation;
import dev.agentcontext.sample.order.messaging.OrderEvents;
import dev.agentcontext.sample.order.repo.OrderRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Service
public class OrderServiceImpl implements OrderService {
    private final OrderRepository orders;
    private final PricingService pricing;
    private final InventoryService inventory;
    private final PaymentService payments;
    private final OrderEvents events;
    private final ConcurrentMap<String, Reservation> reservations = new ConcurrentHashMap<>();

    public OrderServiceImpl(
            OrderRepository orders,
            PricingService pricing,
            InventoryService inventory,
            PaymentService payments
    ) {
        this(orders, pricing, inventory, payments, null);
    }

    public OrderServiceImpl(
            OrderRepository orders,
            PricingService pricing,
            InventoryService inventory,
            PaymentService payments,
            OrderEvents events
    ) {
        this.orders = orders;
        this.pricing = pricing;
        this.inventory = inventory;
        this.payments = payments;
        this.events = events;
    }

    @Override
    public OrderReceipt place(PlaceOrderCommand command) {
        validate(command);
        return orders.findByIdempotencyKey(command.idempotencyKey())
                .map(existing -> new OrderReceipt(existing, true))
                .orElseGet(() -> placeNew(command));
    }

    @Override
    public Order get(String orderId) {
        return orders.findById(orderId)
                .orElseThrow(() -> new OrderException("not-found", "order " + orderId + " was not found"));
    }

    @Override
    public Order cancel(String orderId) {
        Order order = get(orderId);
        if (order.status() == OrderStatus.CANCELLED) {
            return order;
        }
        order.markCancelled();
        Reservation reservation = reservations.remove(order.idempotencyKey());
        if (reservation != null) {
            inventory.release(reservation);
        }
        orders.save(order);
        return order;
    }

    private OrderReceipt placeNew(PlaceOrderCommand command) {
        CustomerSnapshot customer = command.customer();
        PriceQuote quote = pricing.price(customer, command.items(), command.shipToRegion());
        Reservation reservation = inventory.reserve(command.idempotencyKey(), command.items());
        reservations.put(command.idempotencyKey(), reservation);
        Order order = new Order(
                "ord_" + UUID.randomUUID(),
                command.idempotencyKey(),
                customer,
                quote.lines(),
                command.shipToRegion(),
                quote.subtotal(),
                quote.discount(),
                quote.tax(),
                quote.shipping(),
                quote.total()
        );
        try {
            order.markReserved();
            PaymentResult payment = payments.authorize(new PaymentRequest(
                    command.idempotencyKey(),
                    customer.getCustomerId(),
                    customer.getTier(),
                    quote.total(),
                    command.shipToRegion()
            ));
            if (!payment.authorized()) {
                order.markFailed();
                orders.save(order);
                inventory.release(reservation);
                reservations.remove(command.idempotencyKey());
                throw new OrderException("payment-declined", payment.reason());
            }
            order.markAuthorized(payment.reference());
            order.markPaid();
            orders.save(order);
            if (events != null) {
                events.publishPaid(order.id());
            }
            return new OrderReceipt(order, false);
        } catch (OrderException exception) {
            if (order.status() != OrderStatus.FAILED && order.status() != OrderStatus.PAID) {
                order.markFailed();
                orders.save(order);
                inventory.release(reservation);
                reservations.remove(command.idempotencyKey());
            }
            throw exception;
        }
    }

    private static void validate(PlaceOrderCommand command) {
        if (command == null) {
            throw new OrderException("invalid", "command is required");
        }
        if (command.idempotencyKey() == null || command.idempotencyKey().isBlank()) {
            throw new OrderException("invalid", "idempotency key is required");
        }
        CustomerSnapshot customer = command.customer();
        if (customer == null || customer.getCustomerId() == null || customer.getCustomerId().isBlank()) {
            throw new OrderException("invalid", "customer id is required");
        }
        if (customer.getEmail() == null || !customer.getEmail().contains("@")) {
            throw new OrderException("invalid", "a real email is required");
        }
        if (customer.isTaxExempt() && customer.getTier() == null) {
            throw new OrderException("invalid", "tax exempt customers still need a tier");
        }
        List<LineItem> items = command.items();
        if (items == null || items.isEmpty()) {
            throw new OrderException("invalid", "at least one line is required");
        }
        if (command.shipToRegion() == null || command.shipToRegion().isBlank()) {
            throw new OrderException("invalid", "ship-to region is required");
        }
    }
}

package dev.agentcontext.sample.order.service;

import dev.agentcontext.sample.order.catalog.PriceBook;
import dev.agentcontext.sample.order.domain.CustomerSnapshot;
import dev.agentcontext.sample.order.domain.CustomerTier;
import dev.agentcontext.sample.order.domain.LineItem;
import dev.agentcontext.sample.order.domain.OrderException;
import dev.agentcontext.sample.order.domain.OrderReceipt;
import dev.agentcontext.sample.order.domain.OrderStatus;
import dev.agentcontext.sample.order.domain.PlaceOrderCommand;
import dev.agentcontext.sample.order.repo.InMemoryInventoryRepository;
import dev.agentcontext.sample.order.repo.InMemoryOrderRepository;
import dev.agentcontext.sample.order.repo.InventoryRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderServiceTest {
    @Test
    void placeIsIdempotentAndCancellable() {
        InventoryRepository stock = new InMemoryInventoryRepository();
        OrderService orders = service(stock);
        PlaceOrderCommand command = command("key-1", "CAB-USB-C", 2);
        OrderReceipt first = orders.place(command);
        assertEquals(OrderStatus.PAID, first.status());
        assertFalse(first.replayed());
        assertEquals("ada@example.com", first.order().customer().getEmail());
        assertTrue(first.order().customer().isTaxExempt());

        OrderReceipt second = orders.place(command);
        assertTrue(second.replayed());
        assertEquals(first.orderId(), second.orderId());

        OrderException cancelled = assertThrows(OrderException.class, () -> orders.cancel(first.orderId()));
        assertEquals("already-paid", cancelled.code());
        assertEquals(398, stock.available("CAB-USB-C").orElseThrow());
    }

    @Test
    void unknownSkuDoesNotLeaveAPaidOrder() {
        OrderService orders = service(new InMemoryInventoryRepository());
        OrderException error = assertThrows(OrderException.class, () -> orders.place(command("key-2", "NO-SUCH", 1)));
        assertEquals("unknown-sku", error.code());
    }

    @Test
    void outOfStockReleasesNothingElse() {
        InventoryRepository stock = new InMemoryInventoryRepository();
        stock.put("MON-27", 0);
        OrderService orders = service(stock);
        OrderException error = assertThrows(OrderException.class, () -> orders.place(command("key-3", "MON-27", 1)));
        assertEquals("out-of-stock", error.code());
        assertEquals(0, stock.available("MON-27").orElseThrow());
    }

    private static OrderService service(InventoryRepository stock) {
        DiscountService discounts = new DiscountServiceImpl();
        TaxService taxes = new TaxServiceImpl();
        ShippingService shipping = new ShippingServiceImpl();
        PricingService pricing = new PricingServiceImpl(new PriceBook(), discounts, taxes, shipping);
        return new OrderServiceImpl(
                new InMemoryOrderRepository(),
                pricing,
                new InventoryServiceImpl(stock),
                new PaymentServiceImpl()
        );
    }

    private static PlaceOrderCommand command(String key, String sku, int quantity) {
        CustomerSnapshot customer = CustomerSnapshot.builder()
                .customerId("cust-1")
                .email("ada@example.com")
                .tier(CustomerTier.GOLD)
                .taxExempt(true)
                .homeRegion("OR")
                .build();
        return new PlaceOrderCommand(key, customer, List.of(new LineItem(sku, quantity)), "OR");
    }
}

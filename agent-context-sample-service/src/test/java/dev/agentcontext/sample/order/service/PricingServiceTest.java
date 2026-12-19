package dev.agentcontext.sample.order.service;

import dev.agentcontext.sample.order.catalog.PriceBook;
import dev.agentcontext.sample.order.domain.CustomerSnapshot;
import dev.agentcontext.sample.order.domain.CustomerTier;
import dev.agentcontext.sample.order.domain.LineItem;
import dev.agentcontext.sample.order.domain.PriceQuote;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PricingServiceTest {
    @Test
    void goldDiscountBeatsStandardAndExemptSkipsTax() {
        PricingService pricing = new PricingServiceImpl(
                new PriceBook(),
                new DiscountServiceImpl(),
                new TaxServiceImpl(),
                new ShippingServiceImpl()
        );
        List<LineItem> items = List.of(new LineItem("KBD-MECH", 2), new LineItem("MSE-WL", 1));
        PriceQuote gold = pricing.price(customer(CustomerTier.GOLD, true), items, "OR");
        PriceQuote standard = pricing.price(customer(CustomerTier.STANDARD, false), items, "CA");
        assertTrue(gold.discount().cents() > standard.discount().cents());
        assertEquals(0, gold.tax().cents());
        assertTrue(standard.tax().cents() > 0);
        assertEquals(gold.subtotal().cents() - gold.discount().cents() + gold.shipping().cents(), gold.total().cents());
    }

    private static CustomerSnapshot customer(CustomerTier tier, boolean taxExempt) {
        return CustomerSnapshot.builder()
                .customerId("cust")
                .email("ada@example.com")
                .tier(tier)
                .taxExempt(taxExempt)
                .homeRegion("CA")
                .build();
    }
}

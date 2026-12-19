package dev.agentcontext.sample.order.service;

import dev.agentcontext.sample.order.catalog.SkuDefinition;
import dev.agentcontext.sample.order.domain.LineItem;
import dev.agentcontext.sample.order.domain.Money;
import dev.agentcontext.sample.order.domain.OrderException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class ShippingServiceImpl implements ShippingService {
    private static final Map<String, Integer> ZONE_CENTS = Map.of(
            "CA", 599,
            "OR", 699,
            "WA", 699,
            "NV", 799,
            "AZ", 899,
            "TX", 999,
            "NY", 1099,
            "FL", 1199
    );

    @Override
    public Money quote(String shipToRegion, List<LineItem> items, List<SkuDefinition> definitions) {
        if (items.size() != definitions.size()) {
            throw new OrderException("shipping-mismatch", "line and catalog sizes differ");
        }
        int grams = 0;
        boolean hazardous = false;
        for (int i = 0; i < items.size(); i++) {
            SkuDefinition definition = definitions.get(i);
            grams += definition.weightGrams() * items.get(i).quantity();
            hazardous = hazardous || definition.hazardous();
        }
        String region = shipToRegion == null ? "" : shipToRegion.trim().toUpperCase(Locale.ROOT);
        long cents = ZONE_CENTS.getOrDefault(region, 1499);
        if (grams > 2_000) {
            cents += 400;
        }
        if (grams > 8_000) {
            cents += 900;
        }
        if (hazardous) {
            cents += 1500;
        }
        if (grams == 0) {
            return Money.zero("USD");
        }
        return Money.of(cents, "USD");
    }
}

package dev.agentcontext.sample.order.service;

import dev.agentcontext.sample.order.domain.CustomerSnapshot;
import dev.agentcontext.sample.order.domain.CustomerTier;
import dev.agentcontext.sample.order.domain.LineItem;
import dev.agentcontext.sample.order.domain.Money;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class DiscountServiceImpl implements DiscountService {
    private static final Map<String, Integer> REGION_BONUS = Map.of(
            "CA", 50,
            "NY", 25,
            "WA", 40,
            "TX", 15,
            "DE", 100,
            "OR", 75
    );

    @Override
    public Money discount(CustomerSnapshot customer, List<LineItem> items, Money subtotal) {
        CustomerTier tier = customer.getTier() == null ? CustomerTier.STANDARD : customer.getTier();
        int basisPoints = tier.discountBasisPoints();
        basisPoints += quantityBreak(items);
        basisPoints += regionBonus(customer.getHomeRegion());
        basisPoints = Math.min(basisPoints, cap(tier, subtotal));
        if (basisPoints <= 0 || subtotal.isZero()) {
            return Money.zero(subtotal.currency());
        }
        return subtotal.timesBasisPoints(basisPoints);
    }

    private static int quantityBreak(List<LineItem> items) {
        int units = 0;
        int distinct = 0;
        for (LineItem item : items) {
            units += item.quantity();
            distinct++;
        }
        int points = 0;
        if (units >= 5) {
            points += 50;
        }
        if (units >= 12) {
            points += 75;
        }
        if (units >= 25) {
            points += 100;
        }
        if (distinct >= 4) {
            points += 40;
        }
        return points;
    }

    private static int regionBonus(String homeRegion) {
        if (homeRegion == null) {
            return 0;
        }
        return REGION_BONUS.getOrDefault(homeRegion.trim().toUpperCase(Locale.ROOT), 0);
    }

    private static int cap(CustomerTier tier, Money subtotal) {
        int cap = switch (tier) {
            case STANDARD -> 400;
            case SILVER -> 700;
            case GOLD -> 1200;
            case ENTERPRISE -> 1800;
        };
        if (subtotal.cents() < 2_000) {
            return Math.min(cap, 200);
        }
        return cap;
    }
}

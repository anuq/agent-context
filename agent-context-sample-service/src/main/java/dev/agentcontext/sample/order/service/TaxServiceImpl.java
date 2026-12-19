package dev.agentcontext.sample.order.service;

import dev.agentcontext.sample.order.domain.CustomerSnapshot;
import dev.agentcontext.sample.order.domain.Money;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Map;

@Service
public class TaxServiceImpl implements TaxService {
    private static final Map<String, Integer> REGION_BASIS_POINTS = Map.ofEntries(
            Map.entry("AL", 400), Map.entry("AZ", 560), Map.entry("CA", 725), Map.entry("CO", 290),
            Map.entry("CT", 635), Map.entry("FL", 600), Map.entry("GA", 400), Map.entry("IL", 625),
            Map.entry("MA", 625), Map.entry("MD", 600), Map.entry("MI", 600), Map.entry("MN", 688),
            Map.entry("NC", 475), Map.entry("NJ", 663), Map.entry("NY", 800), Map.entry("OH", 575),
            Map.entry("OR", 0), Map.entry("PA", 600), Map.entry("TX", 625), Map.entry("WA", 650),
            Map.entry("DE", 0), Map.entry("MT", 0), Map.entry("NH", 0), Map.entry("AK", 0)
    );

    @Override
    public Money tax(CustomerSnapshot customer, String shipToRegion, Money taxable) {
        if (customer.isTaxExempt() || taxable.isZero()) {
            return Money.zero(taxable.currency());
        }
        String region = shipToRegion == null ? "" : shipToRegion.trim().toUpperCase(Locale.ROOT);
        int basisPoints = REGION_BASIS_POINTS.getOrDefault(region, 500);
        if (basisPoints == 0) {
            return Money.zero(taxable.currency());
        }
        long tax = taxable.cents() * basisPoints / 10_000L;
        if (customer.getHomeRegion() != null && customer.getHomeRegion().equalsIgnoreCase(region) && basisPoints > 200) {
            tax -= Math.min(tax, 25);
        }
        return Money.of(Math.max(0, tax), taxable.currency());
    }
}

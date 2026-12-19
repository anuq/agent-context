package dev.agentcontext.sample.order.service;

import dev.agentcontext.sample.order.domain.CustomerSnapshot;
import dev.agentcontext.sample.order.domain.LineItem;
import dev.agentcontext.sample.order.domain.PriceQuote;

import java.util.List;

public interface PricingService {
    PriceQuote price(CustomerSnapshot customer, List<LineItem> items, String shipToRegion);
}

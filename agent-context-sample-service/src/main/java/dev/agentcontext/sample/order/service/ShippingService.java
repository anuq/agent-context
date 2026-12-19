package dev.agentcontext.sample.order.service;

import dev.agentcontext.sample.order.catalog.SkuDefinition;
import dev.agentcontext.sample.order.domain.LineItem;
import dev.agentcontext.sample.order.domain.Money;

import java.util.List;

public interface ShippingService {
    Money quote(String shipToRegion, List<LineItem> items, List<SkuDefinition> definitions);
}

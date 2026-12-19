package dev.agentcontext.sample.order.service;

import dev.agentcontext.sample.order.domain.CustomerSnapshot;
import dev.agentcontext.sample.order.domain.LineItem;
import dev.agentcontext.sample.order.domain.Money;

import java.util.List;

public interface DiscountService {
    Money discount(CustomerSnapshot customer, List<LineItem> items, Money subtotal);
}

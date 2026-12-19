package dev.agentcontext.sample.order.service;

import dev.agentcontext.sample.order.domain.CustomerSnapshot;
import dev.agentcontext.sample.order.domain.Money;

public interface TaxService {
    Money tax(CustomerSnapshot customer, String shipToRegion, Money taxable);
}

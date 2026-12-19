package dev.agentcontext.sample.order.service;

import dev.agentcontext.sample.order.catalog.PriceBook;
import dev.agentcontext.sample.order.catalog.SkuDefinition;
import dev.agentcontext.sample.order.domain.CustomerSnapshot;
import dev.agentcontext.sample.order.domain.LineItem;
import dev.agentcontext.sample.order.domain.Money;
import dev.agentcontext.sample.order.domain.OrderLine;
import dev.agentcontext.sample.order.domain.PriceQuote;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class PricingServiceImpl implements PricingService {
    private final PriceBook priceBook;
    private final DiscountService discounts;
    private final TaxService taxes;
    private final ShippingService shipping;

    public PricingServiceImpl(PriceBook priceBook, DiscountService discounts, TaxService taxes, ShippingService shipping) {
        this.priceBook = priceBook;
        this.discounts = discounts;
        this.taxes = taxes;
        this.shipping = shipping;
    }

    @Override
    public PriceQuote price(CustomerSnapshot customer, List<LineItem> items, String shipToRegion) {
        List<SkuDefinition> definitions = new ArrayList<>();
        Money subtotal = Money.zero("USD");
        for (LineItem item : items) {
            SkuDefinition definition = priceBook.require(item.sku());
            definitions.add(definition);
            Money line = Money.of(definition.unitPrice().cents() * item.quantity(), "USD");
            subtotal = subtotal.plus(line);
        }
        Money discount = discounts.discount(customer, items, subtotal);
        Money taxable = subtotal.minus(discount);
        Money tax = taxes.tax(customer, shipToRegion, taxable);
        Money freight = shipping.quote(shipToRegion, items, definitions);
        Money total = taxable.plus(tax).plus(freight);
        List<OrderLine> lines = allocate(items, definitions, subtotal, discount, tax);
        return new PriceQuote(lines, subtotal, discount, tax, freight, total);
    }

    private static List<OrderLine> allocate(
            List<LineItem> items,
            List<SkuDefinition> definitions,
            Money subtotal,
            Money discount,
            Money tax
    ) {
        List<OrderLine> lines = new ArrayList<>();
        long discountLeft = discount.cents();
        long taxLeft = tax.cents();
        for (int i = 0; i < items.size(); i++) {
            LineItem item = items.get(i);
            SkuDefinition definition = definitions.get(i);
            long lineCents = definition.unitPrice().cents() * item.quantity();
            long lineDiscount;
            long lineTax;
            if (i == items.size() - 1 || subtotal.cents() == 0) {
                lineDiscount = discountLeft;
                lineTax = taxLeft;
            } else {
                lineDiscount = discount.cents() * lineCents / subtotal.cents();
                lineTax = tax.cents() * lineCents / subtotal.cents();
                discountLeft -= lineDiscount;
                taxLeft -= lineTax;
            }
            lines.add(new OrderLine(
                    item.sku(),
                    item.quantity(),
                    definition.unitPrice(),
                    Money.of(lineCents, "USD"),
                    Money.of(lineDiscount, "USD"),
                    Money.of(lineTax, "USD")
            ));
        }
        return List.copyOf(lines);
    }
}

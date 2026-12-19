package dev.agentcontext.sample.order.catalog;

import dev.agentcontext.sample.order.domain.Money;
import dev.agentcontext.sample.order.domain.OrderException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

public final class PriceBook {
    private final Map<String, SkuDefinition> skus;

    public PriceBook() {
        this(defaultCatalog());
    }

    public PriceBook(Map<String, SkuDefinition> skus) {
        this.skus = Map.copyOf(skus);
    }

    public SkuDefinition require(String sku) {
        SkuDefinition definition = skus.get(sku);
        if (definition == null) {
            throw new OrderException("unknown-sku", "no price for " + sku);
        }
        return definition;
    }

    public Optional<SkuDefinition> find(String sku) {
        return Optional.ofNullable(skus.get(sku));
    }

    public int size() {
        return skus.size();
    }

    private static Map<String, SkuDefinition> defaultCatalog() {
        Map<String, SkuDefinition> catalog = new LinkedHashMap<>();
        add(catalog, "CAB-USB-C", "USB-C cable", 1299, 40, false);
        add(catalog, "CAB-HDMI", "HDMI cable", 1899, 80, false);
        add(catalog, "ADP-65W", "65W charger", 3499, 180, false);
        add(catalog, "ADP-100W", "100W charger", 4999, 220, false);
        add(catalog, "HUB-4PORT", "4-port hub", 4299, 140, false);
        add(catalog, "HUB-7PORT", "7-port hub", 6299, 210, false);
        add(catalog, "KBD-MECH", "Mechanical keyboard", 12900, 980, false);
        add(catalog, "MSE-WL", "Wireless mouse", 3900, 120, false);
        add(catalog, "MON-24", "24 inch monitor", 18900, 4200, false);
        add(catalog, "MON-27", "27 inch monitor", 27900, 5600, false);
        add(catalog, "STD-LAPTOP", "Laptop stand", 4599, 900, false);
        add(catalog, "DSK-MAT", "Desk mat", 2499, 400, false);
        add(catalog, "HD-1TB", "1TB SSD", 8900, 50, false);
        add(catalog, "HD-2TB", "2TB SSD", 14900, 52, false);
        add(catalog, "RAM-16", "16GB memory", 5400, 30, false);
        add(catalog, "RAM-32", "32GB memory", 9800, 32, false);
        add(catalog, "CAM-1080", "Webcam", 6900, 180, false);
        add(catalog, "MIC-USB", "USB microphone", 7900, 260, false);
        add(catalog, "SPK-BT", "Bluetooth speaker", 4500, 340, false);
        add(catalog, "BAT-PACK", "Lithium battery pack", 5999, 300, true);
        add(catalog, "CLN-KIT", "Cleaning kit", 1599, 200, false);
        add(catalog, "CASE-13", "13 inch sleeve", 2199, 150, false);
        add(catalog, "CASE-15", "15 inch sleeve", 2499, 180, false);
        add(catalog, "DOCK-TB", "Thunderbolt dock", 19900, 700, false);
        add(catalog, "PEN-STYLUS", "Stylus", 9900, 20, false);
        return catalog;
    }

    private static void add(Map<String, SkuDefinition> catalog, String sku, String name, long cents, int grams, boolean hazardous) {
        catalog.put(sku, new SkuDefinition(sku, name, Money.of(cents, "USD"), grams, hazardous));
    }
}

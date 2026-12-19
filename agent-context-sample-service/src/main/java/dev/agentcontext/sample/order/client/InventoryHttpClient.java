package dev.agentcontext.sample.order.client;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

@Component
public class InventoryHttpClient {
    private final RestTemplate rest;

    public InventoryHttpClient(RestTemplate rest) {
        this.rest = rest;
    }

    public String stock(String sku) {
        return rest.getForObject("http://inventory/stock/" + sku, String.class);
    }
}

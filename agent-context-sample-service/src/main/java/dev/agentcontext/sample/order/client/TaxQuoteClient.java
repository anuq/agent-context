package dev.agentcontext.sample.order.client;

import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

@Component
public class TaxQuoteClient {
    private final WebClient web;

    public TaxQuoteClient(WebClient web) {
        this.web = web;
    }

    public String rate(String region) {
        return web.get().uri("http://tax/rates/" + region).retrieve().bodyToMono(String.class).block();
    }
}

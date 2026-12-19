package dev.agentcontext.sample.order.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "payment", url = "${payment.url}", path = "/payments")
public interface PaymentClient {
    @PostMapping("/authorizations")
    String authorize(@RequestBody String body);
}

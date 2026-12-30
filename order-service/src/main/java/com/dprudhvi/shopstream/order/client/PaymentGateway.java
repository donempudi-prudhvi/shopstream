package com.dprudhvi.shopstream.order.client;

import org.springframework.stereotype.Component;

import com.dprudhvi.shopstream.order.client.dto.PaymentRequest;
import com.dprudhvi.shopstream.order.client.dto.PaymentResponse;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;

@Component
public class PaymentGateway {
    private final PaymentClient paymentClient;

    public PaymentGateway(PaymentClient paymentClient){
        this.paymentClient = paymentClient;
    }

    @CircuitBreaker(name = "payment")
    public PaymentResponse charge(PaymentRequest request, String token){
        return paymentClient.chargePayment(request, token);
    } 
    
    @CircuitBreaker(name = "payment")
    public PaymentResponse find(Long orderId, String token){
        return paymentClient.getPayment(orderId, token);
    } 
}

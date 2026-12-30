package com.dprudhvi.shopstream.order.client;


import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.dprudhvi.shopstream.order.client.dto.PaymentRequest;
import com.dprudhvi.shopstream.order.client.dto.PaymentResponse;
import com.dprudhvi.shopstream.order.exception.PaymentNotFoundException;
import com.dprudhvi.shopstream.order.exception.PaymentRejectedException;
import com.dprudhvi.shopstream.order.exception.RemoteServiceException;

@Component
public class PaymentClient {
    private final RestClient restClient;

    public PaymentClient(RestClient paymentRestClient){
        this.restClient = paymentRestClient;
    }
    
    @Retryable(includes = RemoteServiceException.class, maxRetries = 2, delay = 200, jitter = 100)
    public PaymentResponse chargePayment(PaymentRequest request, String token){
        try{
            return this.restClient.post()
                                    .uri("/api/payments")
                                    .headers(h -> h.setBearerAuth(token))
                                    .body(request)
                                    .retrieve()
                                    .onStatus(status -> status.value() == 409, (req, res)->{
                                        throw new PaymentRejectedException(request.orderId());
                                    })
                                    .body(PaymentResponse.class);
        }catch(RestClientException ex){
            throw new RemoteServiceException("payment-service", ex);
        }
    }
    @Retryable(includes = RemoteServiceException.class, maxRetries = 2, delay = 200, jitter = 100)
    public PaymentResponse getPayment(Long orderId, String token){
        try{
            return this.restClient.get()
                                    .uri("/api/payments/{orderId}", orderId)
                                    .headers(h -> h.setBearerAuth(token))
                                    .retrieve()
                                    .onStatus(status -> status.value() == 404, (req, res)->{
                                        throw new PaymentNotFoundException(orderId);
                                    })
                                    .body(PaymentResponse.class);
        }catch(RestClientException ex){
            throw new RemoteServiceException("payment-service", ex);
        }
    }
}

package com.dprudhvi.shopstream.order.client;

import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.dprudhvi.shopstream.order.client.dto.ReservationRequest;
import com.dprudhvi.shopstream.order.client.dto.ReservationResponse;
import com.dprudhvi.shopstream.order.exception.RemoteServiceException;
import com.dprudhvi.shopstream.order.exception.StockUnavailableException;

@Component
public class InventoryClient {
    
    private final RestClient inventoryRestClient;

    public InventoryClient(RestClient inventoryRestClient){
        this.inventoryRestClient = inventoryRestClient;
    }

    @Retryable(includes = RemoteServiceException.class, maxRetries = 2, delay = 200, jitter = 100)
    public ReservationResponse reserveStock(ReservationRequest request, String token){
        try{
            return inventoryRestClient.post()
                            .uri("/api/inventory/reservations")
                            .headers(h -> h.setBearerAuth(token))
                            .body(request)
                            .retrieve()
                            .onStatus(status -> status.value() == 409 || status.value() == 404, (req, res)->{
                                throw new StockUnavailableException(request.productId());
                            })
                            .body(ReservationResponse.class);

        }catch(RestClientException ex){
            throw new RemoteServiceException("inventory-service", ex);
        }
    }
    
    @Retryable(includes = RemoteServiceException.class, maxRetries = 2, delay = 200, jitter = 100)
    public void releaseStock(Long orderId, Long productId, String token){
        try{
            this.inventoryRestClient.delete().uri("/api/inventory/reservations/{orderId}/{productId}", orderId,productId)
                        .headers(h -> h.setBearerAuth(token))
                        .retrieve()
                        .onStatus(status -> status.value() == 404, (req, res)->{ })
                        .toBodilessEntity();

        }catch(RestClientException ex){
            throw new RemoteServiceException("inventory-service", ex);
        }
    }
}

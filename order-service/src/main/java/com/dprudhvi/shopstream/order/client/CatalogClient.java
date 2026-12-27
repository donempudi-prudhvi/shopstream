package com.dprudhvi.shopstream.order.client;

import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.dprudhvi.shopstream.order.client.dto.ProductResponse;
import com.dprudhvi.shopstream.order.exception.ProductNotFoundException;
import com.dprudhvi.shopstream.order.exception.RemoteServiceException;


@Component
public class CatalogClient {
    private final RestClient restClient;

    public CatalogClient(RestClient catalogRestClient){
        this.restClient = catalogRestClient;
    }
    @Retryable(includes = RemoteServiceException.class, maxRetries = 2, delay = 200, jitter = 100)
    public ProductResponse getProduct(Long productId){
        try{
            return  this.restClient.get()
                    .uri("/api/products/{id}", productId)
                    .retrieve()
                    .onStatus(status -> status.value() == 404, (request, response) ->{
                        throw new ProductNotFoundException(productId);
                    })
                    .body(ProductResponse.class);
        }catch(RestClientException ex){
            throw new RemoteServiceException("catalog-service", ex);
        }
    }
}

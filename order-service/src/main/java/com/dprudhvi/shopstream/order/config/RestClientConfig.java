package com.dprudhvi.shopstream.order.config;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {
    
    @Bean
    public RestClient catalogRestClient(@Value("${app.clients.catalog-url}") String url){
        return build(url);   
    }

    @Bean
    public RestClient inventoryRestClient(@Value("${app.clients.inventory-url}") String url){
        return build(url);   
    }

    @Bean
    public RestClient paymentRestClient(@Value("${app.clients.payment-url}") String url){
        return build(url);   
    }
    private RestClient build(String url){
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }
}

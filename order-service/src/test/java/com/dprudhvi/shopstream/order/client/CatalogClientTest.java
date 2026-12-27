package com.dprudhvi.shopstream.order.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import java.net.SocketTimeoutException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

import com.dprudhvi.shopstream.order.client.dto.ProductResponse;
import com.dprudhvi.shopstream.order.exception.ProductNotFoundException;
import com.dprudhvi.shopstream.order.exception.RemoteServiceException;

public class CatalogClientTest {

    private MockRestServiceServer server;
    private CatalogClient client;

    /** The real client, but its HTTP calls go to a fake server instead of the network. */
    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://catalog");
        server = MockRestServiceServer.bindTo(builder).build();   // must come before builder.build()
        client = new CatalogClient(builder.build());
    }

    @Test
    void getProduct_readsTheFieldsWeNeed_andIgnoresTheRest() {
        // description and createdAt are sent by catalog, but our own ProductResponse doesn't have them
        givenCatalogReplies(withSuccess("""
                {"id":10,"name":"Keyboard","description":"Mechanical","price":2500.00,"createdAt":"2026-01-01T00:00:00Z"}
                """, MediaType.APPLICATION_JSON));

        ProductResponse product = client.getProduct(10L);

        assertEquals(new ProductResponse(10L, "Keyboard", new BigDecimal("2500.00")), product);
        server.verify();
    }

    @Test
    void getProduct_throwsProductNotFound_on404() {
        givenCatalogReplies(withResourceNotFound());

        assertThrows(ProductNotFoundException.class, () -> client.getProduct(10L));
    }

    @Test
    void getProduct_throwsRemoteService_on500() {
        givenCatalogReplies(withServerError());

        assertThrows(RemoteServiceException.class, () -> client.getProduct(10L));
    }

    @Test
    void getProduct_throwsRemoteService_andKeepsTheCause_onTimeout() {
        SocketTimeoutException timeout = new SocketTimeoutException("timed out");
        givenCatalogReplies(withException(timeout));

        RemoteServiceException ex = assertThrows(RemoteServiceException.class, () -> client.getProduct(10L));

        assertEquals("Call to catalog-service failed", ex.getMessage());
        // ours -> Spring's ResourceAccessException -> the original, so the log shows what really happened
        assertEquals(timeout, ex.getCause().getCause());
    }

    private void givenCatalogReplies(ResponseCreator reply) {
        server.expect(requestTo("http://catalog/api/products/10"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(reply);
    }
}

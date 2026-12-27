package com.dprudhvi.shopstream.order.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.dprudhvi.shopstream.order.OrderServiceApplication;
import com.dprudhvi.shopstream.order.client.dto.PaymentRequest;
import com.dprudhvi.shopstream.order.client.dto.ReservationRequest;
import com.dprudhvi.shopstream.order.client.entity.PaymentStatus;
import com.dprudhvi.shopstream.order.exception.PaymentRejectedException;
import com.dprudhvi.shopstream.order.exception.RemoteServiceException;
import com.dprudhvi.shopstream.order.exception.StockUnavailableException;


@SpringJUnitConfig
public class ClientRetryTest {

    private static final String TOKEN = "token";
    private static final String PAYMENTS = "http://service/api/payments";
    private static final String RESERVATIONS = "http://service/api/inventory/reservations";
    private static final PaymentRequest CHARGE = new PaymentRequest(1L, new BigDecimal("350.00"));
    private static final ReservationRequest RESERVE = new ReservationRequest(1L, 10L, 2);

    /** A tiny application: only the three clients, one fake server, and retries switched on. */
    @Configuration
    @EnableResilientMethods
    @Import({CatalogClient.class, InventoryClient.class, PaymentClient.class})
    static class Config {

        @Bean
        RestClient.Builder builder() {
            return RestClient.builder().baseUrl("http://service");
        }

        @Bean
        MockRestServiceServer server(RestClient.Builder builder) {
            return MockRestServiceServer.bindTo(builder).build();
        }

        /** Asks for the server only so that it is attached to the builder before build() is called. */
        @Bean
        RestClient restClient(RestClient.Builder builder, MockRestServiceServer server) {
            return builder.build();
        }
    }

    @Autowired
    private MockRestServiceServer server;

    @Autowired
    private CatalogClient catalogClient;

    @Autowired
    private InventoryClient inventoryClient;

    @Autowired
    private PaymentClient paymentClient;

    /** All tests share one server, so forget what the previous test expected. */
    @BeforeEach
    void setUp() {
        server.reset();
    }

    /*-------A HICCUP: fails once, then works--------*/

    @Test
    void chargePayment_succeedsOnTheSecondCall() {
        failsOnceThenReplies(PAYMENTS, """
                {"id":7,"orderId":1,"amount":350.00,"status":"COMPLETED"}
                """);

        assertEquals(PaymentStatus.COMPLETED, paymentClient.chargePayment(CHARGE, TOKEN).status());
        server.verify();   // both calls really happened
    }

    @Test
    void getProduct_succeedsOnTheSecondCall() {
        failsOnceThenReplies("http://service/api/products/10", """
                {"id":10,"name":"Keyboard","price":100.00}
                """);

        assertEquals(10L, catalogClient.getProduct(10L).id());
        server.verify();
    }

    @Test
    void reserveStock_succeedsOnTheSecondCall() {
        failsOnceThenReplies(RESERVATIONS, """
                {"id":5,"orderId":1,"productId":10,"quantity":2,"status":"RESERVED"}
                """);

        assertEquals(5L, inventoryClient.reserveStock(RESERVE, TOKEN).id());
        server.verify();
    }

    @Test
    void releaseStock_succeedsOnTheSecondCall() {
        failsOnceThenReplies(RESERVATIONS + "/1/10", "");

        inventoryClient.releaseStock(1L, 10L, TOKEN);

        server.verify();
    }

    /*-------REALLY DOWN: give up after the first call and two retries--------*/

    @Test
    void chargePayment_givesUpAfterThreeCalls() {
        server.expect(times(3), requestTo(PAYMENTS)).andRespond(withServerError());

        assertThrows(RemoteServiceException.class, () -> paymentClient.chargePayment(CHARGE, TOKEN));

        server.verify();
    }

    /*-------A CLEAR NO: asking again won't change the answer--------*/

    @Test
    void chargePayment_isNotRetried_whenRejected() {
        server.expect(once(), requestTo(PAYMENTS)).andRespond(withStatus(HttpStatus.CONFLICT));

        assertThrows(PaymentRejectedException.class, () -> paymentClient.chargePayment(CHARGE, TOKEN));
    }

    @Test
    void reserveStock_isNotRetried_whenOutOfStock() {
        server.expect(once(), requestTo(RESERVATIONS)).andRespond(withStatus(HttpStatus.CONFLICT));

        assertThrows(StockUnavailableException.class, () -> inventoryClient.reserveStock(RESERVE, TOKEN));
    }

    /*-------THE SWITCH--------*/

    /** Config above switches retries on for this test only, so check that the real application does too. */
    @Test
    void retriesAreSwitchedOnInTheRealApplication() {
        assertTrue(OrderServiceApplication.class.isAnnotationPresent(EnableResilientMethods.class));
    }

    private void failsOnceThenReplies(String url, String json) {
        server.expect(once(), requestTo(url)).andRespond(withServerError());
        server.expect(once(), requestTo(url)).andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }
}

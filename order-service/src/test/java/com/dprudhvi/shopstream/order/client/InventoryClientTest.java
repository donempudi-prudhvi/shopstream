package com.dprudhvi.shopstream.order.client;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import java.net.SocketTimeoutException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

import com.dprudhvi.shopstream.order.client.dto.ReservationRequest;
import com.dprudhvi.shopstream.order.client.dto.ReservationResponse;
import com.dprudhvi.shopstream.order.client.entity.ReservationStatus;
import com.dprudhvi.shopstream.order.exception.RemoteServiceException;
import com.dprudhvi.shopstream.order.exception.StockUnavailableException;

public class InventoryClientTest {

    private static final String TOKEN = "token";
    private static final ReservationRequest REQUEST = new ReservationRequest(1L, 10L, 2);

    private MockRestServiceServer server;
    private InventoryClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://inventory");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new InventoryClient(builder.build());
    }

    /*-------RESERVE--------*/

    @Test
    void reserveStock_sendsTheRequestWithTheToken_andReadsTheReply() {
        givenReserveReplies(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body("""
                {"id":5,"orderId":1,"productId":10,"quantity":2,"status":"RESERVED","createdAt":"2026-01-01T00:00:00Z"}
                """));

        ReservationResponse response = client.reserveStock(REQUEST, TOKEN);

        assertEquals(5L, response.id());
        assertEquals(ReservationStatus.RESERVED, response.status());
        server.verify();
    }

    @Test
    void reserveStock_throwsStockUnavailable_on409_whenThereIsNotEnoughStock() {
        givenReserveReplies(withStatus(HttpStatus.CONFLICT));

        assertThrows(StockUnavailableException.class, () -> client.reserveStock(REQUEST, TOKEN));
    }

    @Test
    void reserveStock_throwsStockUnavailable_on404_whenInventoryDoesNotKnowTheProduct() {
        givenReserveReplies(withResourceNotFound());

        assertThrows(StockUnavailableException.class, () -> client.reserveStock(REQUEST, TOKEN));
    }

    @Test
    void reserveStock_throwsRemoteService_on500() {
        givenReserveReplies(withServerError());

        assertThrows(RemoteServiceException.class, () -> client.reserveStock(REQUEST, TOKEN));
    }

    @Test
    void reserveStock_throwsRemoteService_onTimeout() {
        givenReserveReplies(withException(new SocketTimeoutException("timed out")));

        assertThrows(RemoteServiceException.class, () -> client.reserveStock(REQUEST, TOKEN));
    }

    /*-------RELEASE--------*/

    @Test
    void releaseStock_sendsADeleteWithTheToken() {
        givenReleaseReplies(withNoContent());

        client.releaseStock(1L, 10L, TOKEN);

        server.verify();   // nothing is returned, so the call itself is what we check
    }

    @Test
    void releaseStock_isFine_on404_becauseThereWasNothingToRelease() {
        givenReleaseReplies(withResourceNotFound());

        assertDoesNotThrow(() -> client.releaseStock(1L, 10L, TOKEN));
    }

    @Test
    void releaseStock_throwsRemoteService_on500() {
        givenReleaseReplies(withServerError());

        assertThrows(RemoteServiceException.class, () -> client.releaseStock(1L, 10L, TOKEN));
    }

    @Test
    void releaseStock_throwsRemoteService_onTimeout() {
        givenReleaseReplies(withException(new SocketTimeoutException("timed out")));

        assertThrows(RemoteServiceException.class, () -> client.releaseStock(1L, 10L, TOKEN));
    }

    /*-------HELPERS--------*/

    private void givenReserveReplies(ResponseCreator reply) {
        server.expect(requestTo("http://inventory/api/inventory/reservations"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer " + TOKEN))
                .andExpect(content().json("""
                        {"orderId":1,"productId":10,"quantity":2}
                        """))
                .andRespond(reply);
    }

    private void givenReleaseReplies(ResponseCreator reply) {
        server.expect(requestTo("http://inventory/api/inventory/reservations/1/10"))   // order id first, then product id
                .andExpect(method(HttpMethod.DELETE))
                .andExpect(header("Authorization", "Bearer " + TOKEN))
                .andRespond(reply);
    }
}

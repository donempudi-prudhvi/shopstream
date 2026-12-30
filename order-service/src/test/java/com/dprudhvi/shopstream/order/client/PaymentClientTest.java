package com.dprudhvi.shopstream.order.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import java.math.BigDecimal;
import java.net.SocketTimeoutException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

import com.dprudhvi.shopstream.order.client.dto.PaymentRequest;
import com.dprudhvi.shopstream.order.client.dto.PaymentResponse;
import com.dprudhvi.shopstream.order.client.entity.PaymentStatus;
import com.dprudhvi.shopstream.order.exception.PaymentNotFoundException;
import com.dprudhvi.shopstream.order.exception.PaymentRejectedException;
import com.dprudhvi.shopstream.order.exception.RemoteServiceException;

public class PaymentClientTest {

    private static final String TOKEN = "token";
    private static final PaymentRequest REQUEST = new PaymentRequest(1L, new BigDecimal("350.00"));

    private MockRestServiceServer server;
    private PaymentClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://payment");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new PaymentClient(builder.build());
    }

    @Test
    void chargePayment_sendsTheRequestWithTheToken_andReadsTheReply() {
        givenPaymentReplies(created("COMPLETED"));

        PaymentResponse response = client.chargePayment(REQUEST, TOKEN);

        assertEquals(PaymentStatus.COMPLETED, response.status());
        assertEquals(new BigDecimal("350.00"), response.amount());
        server.verify();
    }

    @Test
    void chargePayment_returnsDeclined_becauseItIsAnAnswerAndNotAnError() {
        givenPaymentReplies(created("DECLINED"));

        assertEquals(PaymentStatus.DECLINED, client.chargePayment(REQUEST, TOKEN).status());
    }

    @Test
    void chargePayment_throwsPaymentRejected_on409() {
        givenPaymentReplies(withStatus(HttpStatus.CONFLICT));

        assertThrows(PaymentRejectedException.class, () -> client.chargePayment(REQUEST, TOKEN));
    }

    @Test
    void chargePayment_throwsRemoteService_on500() {
        givenPaymentReplies(withServerError());

        assertThrows(RemoteServiceException.class, () -> client.chargePayment(REQUEST, TOKEN));
    }

    @Test
    void chargePayment_throwsRemoteService_onTimeout_whenTheCustomerMayHavePaid() {
        givenPaymentReplies(withException(new SocketTimeoutException("timed out")));

        assertThrows(RemoteServiceException.class, () -> client.chargePayment(REQUEST, TOKEN));
    }

    @Test
    void getPayment_sendsTheRequestWithTheToken_andReadsTheReply() {
        givenGetPaymentReplies(created("COMPLETED"));

        PaymentResponse response = client.getPayment(REQUEST.orderId(), TOKEN);

        assertEquals(PaymentStatus.COMPLETED, response.status());
        assertEquals(new BigDecimal("350.00"), response.amount());
        server.verify();
    }

    @Test
    void getPayment_throwsPaymentNotFoundException_whenPaymentNotFound() {
        givenGetPaymentReplies(withResourceNotFound());
        assertThrows(PaymentNotFoundException.class, () -> client.getPayment(REQUEST.orderId(), TOKEN));
    }

    @Test
    void getPayment_throwsRemoteService_on500() {
        givenGetPaymentReplies(withServerError());
        assertThrows(RemoteServiceException.class, () -> client.getPayment(REQUEST.orderId(), TOKEN));
    }

    /*-------HELPERS--------*/

    private void givenGetPaymentReplies(ResponseCreator reply) {
    server.expect(requestTo("http://payment/api/payments/1"))
            .andExpect(method(HttpMethod.GET))
            .andExpect(header("Authorization", "Bearer " + TOKEN))
            .andRespond(reply);
    }

    private void givenPaymentReplies(ResponseCreator reply) {
        server.expect(requestTo("http://payment/api/payments"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer " + TOKEN))
                .andExpect(content().json("""
                        {"orderId":1,"amount":350.00}
                        """))
                .andRespond(reply);
    }

    private ResponseCreator created(String status) {
        return withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body("""
                {"id":7,"orderId":1,"amount":350.00,"status":"%s","createdAt":"2026-01-01T00:00:00Z"}
                """.formatted(status));
    }
}

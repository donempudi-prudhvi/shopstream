package com.dprudhvi.shopstream.order.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.dprudhvi.shopstream.order.config.AuthnConfig;
import com.dprudhvi.shopstream.order.config.SecurityConfig;
import com.dprudhvi.shopstream.order.dto.OrderItemRequest;
import com.dprudhvi.shopstream.order.dto.OrderItemResponse;
import com.dprudhvi.shopstream.order.dto.OrderRequest;
import com.dprudhvi.shopstream.order.dto.OrderResponse;
import com.dprudhvi.shopstream.order.entity.OrderStatus;
import com.dprudhvi.shopstream.order.exception.OrderNotFoundException;
import com.dprudhvi.shopstream.order.exception.ProductNotFoundException;
import com.dprudhvi.shopstream.order.exception.RemoteServiceException;
import com.dprudhvi.shopstream.order.service.OrderService;

@WebMvcTest
@Import({SecurityConfig.class, AuthnConfig.class})
public class OrderControllerTest {

    private static final String EMAIL = "a@b.com";
    private static final String VALID_ORDER = """
            {"items":[{"productId":10,"quantity":2}]}
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OrderService service;

    /*-------POST--------*/

    @Test
    void placeOrder_returns201_andTakesEmailAndTokenFromTheJwt() throws Exception {
        when(service.placeOrder(any(), any(), any())).thenReturn(order(OrderStatus.CONFIRMED));

        placeOrder(VALID_ORDER)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.items[0].productId").value(10))
                .andExpect(jsonPath("$.items[0].unitPrice").value(100.00));

        verify(service).placeOrder(new OrderRequest(List.of(new OrderItemRequest(10L, 2))), EMAIL, "raw-token");
    }

    @Test
    void placeOrder_ignoresAnEmailInTheBody() throws Exception {
        when(service.placeOrder(any(), any(), any())).thenReturn(order(OrderStatus.CONFIRMED));

        placeOrder("""
                {"customerEmail":"victim@b.com","items":[{"productId":10,"quantity":2}]}
                """).andExpect(status().isCreated());

        verify(service).placeOrder(any(), eq(EMAIL), any());
    }

    @Test
    void placeOrder_returns201_evenWhenTheOrderIsCancelled() throws Exception {
        when(service.placeOrder(any(), any(), any())).thenReturn(order(OrderStatus.CANCELLED));

        placeOrder(VALID_ORDER)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void placeOrder_returns404_whenAProductDoesNotExist() throws Exception {
        when(service.placeOrder(any(), any(), any())).thenThrow(new ProductNotFoundException(10L));

        placeOrder(VALID_ORDER)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Product not found"));
    }

    @Test
    void placeOrder_returns503_withoutNamingTheServiceThatFailed() throws Exception {
        when(service.placeOrder(any(), any(), any()))
                .thenThrow(new RemoteServiceException("catalog-service", new RuntimeException("timed out")));

        placeOrder(VALID_ORDER)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(not(containsString("catalog"))));
    }

    /*-------VALIDATION: the service must never be reached--------*/

    @Test
    void placeOrder_returns400_whenItemsIsEmpty() throws Exception {
        placeOrder("""
                {"items":[]}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.items").exists());

        verifyNoInteractions(service);
    }

    @Test
    void placeOrder_returns400_whenItemsIsMissing() throws Exception {
        placeOrder("{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.items").exists());

        verifyNoInteractions(service);
    }

    @Test
    void placeOrder_returns400_whenQuantityIsNegative() throws Exception {
        placeOrder("""
                {"items":[{"productId":10,"quantity":-1}]}
                """)
                .andExpect(status().isBadRequest())
                // the key contains dots and brackets, so jsonPath needs the ['...'] form
                .andExpect(jsonPath("$.errors['items[0].quantity']").exists());

        verifyNoInteractions(service);
    }

    @Test
    void placeOrder_returns400_whenProductIdIsMissing() throws Exception {
        placeOrder("""
                {"items":[{"quantity":1}]}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['items[0].productId']").exists());

        verifyNoInteractions(service);
    }

    @Test
    void placeOrder_returns400_whenAnItemIsNull() throws Exception {
        placeOrder("""
                {"items":[null]}
                """).andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void placeOrder_returns401_withoutAToken() throws Exception {
        mockMvc.perform(post("/api/orders")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(VALID_ORDER))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    /*-------GET--------*/

    @Test
    void getOrder_returns200_andSearchesWithTheEmailFromTheJwt() throws Exception {
        when(service.getById(1L, EMAIL)).thenReturn(order(OrderStatus.PENDING));

        mockMvc.perform(get("/api/orders/1").with(jwt().jwt(token -> token.subject(EMAIL))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void getOrder_returns404_whenNotFound() throws Exception {
        when(service.getById(99L, EMAIL)).thenThrow(new OrderNotFoundException(99L));

        mockMvc.perform(get("/api/orders/99").with(jwt().jwt(token -> token.subject(EMAIL))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Order not found"));
    }

    @Test
    void getOrder_returns401_withoutAToken() throws Exception {
        mockMvc.perform(get("/api/orders/1")).andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    /*-------SETTLE--------*/

    @Test
    void settle_returns200_andTakesEmailAndTokenFromTheJwt() throws Exception {
        when(service.settle(1L, EMAIL, "raw-token")).thenReturn(order(OrderStatus.CONFIRMED));

        settle(1L)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void settle_returns404_whenNotFound() throws Exception {
        when(service.settle(99L, EMAIL, "raw-token")).thenThrow(new OrderNotFoundException(99L));

        settle(99L)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Order not found"));
    }

    @Test
    void settle_returns409_whenAnotherRequestSettledItFirst() throws Exception {
        when(service.settle(1L, EMAIL, "raw-token")).thenThrow(new OptimisticLockingFailureException("stale version"));

        settle(1L)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Resource Conflict"));
    }

    @Test
    void settle_returns401_withoutAToken() throws Exception {
        mockMvc.perform(post("/api/orders/1/settle")).andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    /*-------HELPERS--------*/

    /** Sends the order as a logged-in customer: the subject is their email, the token value is the raw JWT. */
    private ResultActions placeOrder(String body) throws Exception {
        return mockMvc.perform(post("/api/orders")
                .with(jwt().jwt(token -> token.subject(EMAIL).tokenValue("raw-token")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions settle(Long id) throws Exception {
        return mockMvc.perform(post("/api/orders/{id}/settle", id)
                .with(jwt().jwt(token -> token.subject(EMAIL).tokenValue("raw-token"))));
    }

    private OrderResponse order(OrderStatus status) {
        return new OrderResponse(1L, status, new BigDecimal("200.00"),
                List.of(new OrderItemResponse(10L, 2, new BigDecimal("100.00"))), Instant.now());
    }
}

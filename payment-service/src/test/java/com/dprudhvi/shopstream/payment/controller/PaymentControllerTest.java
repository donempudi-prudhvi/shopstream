package com.dprudhvi.shopstream.payment.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.dprudhvi.shopstream.payment.config.AuthnConfig;
import com.dprudhvi.shopstream.payment.config.SecurityConfig;
import com.dprudhvi.shopstream.payment.dto.PaymentResponse;
import com.dprudhvi.shopstream.payment.entity.PaymentStatus;
import com.dprudhvi.shopstream.payment.exception.PaymentAmountMismatchException;
import com.dprudhvi.shopstream.payment.exception.PaymentNotFoundException;
import com.dprudhvi.shopstream.payment.exception.PaymentNotRefundableException;
import com.dprudhvi.shopstream.payment.service.PaymentService;

@WebMvcTest
@Import({SecurityConfig.class, AuthnConfig.class})
public class PaymentControllerTest {
    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private  PaymentService service;

    @Test
    void charge_returns201_whenCompleted() throws Exception {
        when(service.charge(eq(2001L), any(BigDecimal.class)))
            .thenReturn(new PaymentResponse(1L, 2001L, new BigDecimal("499.00"),
                    PaymentStatus.COMPLETED, Instant.now()));
        
        mockMvc.perform(post("/api/payments")
                    .with(jwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"orderId":2001,"amount":499.00}
                            """))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.orderId").value(2001))
                    .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void charge_returns201_whenDeclined() throws Exception {
        when(service.charge(eq(2001L), any(BigDecimal.class)))
            .thenReturn(new PaymentResponse(1L, 2001L, new BigDecimal("10000.01"),
                    PaymentStatus.DECLINED, Instant.now()));
        
        mockMvc.perform(post("/api/payments")
                    .with(jwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"orderId":2001,"amount":10000.01}
                            """))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.orderId").value(2001))
                    .andExpect(jsonPath("$.status").value("DECLINED"));
    }

    @Test
    void charge_returns409_whenPaymentMisMatched() throws Exception {
        when(service.charge(eq(2001L), any(BigDecimal.class))).thenThrow(PaymentAmountMismatchException.class);
        mockMvc.perform(post("/api/payments")
                    .with(jwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"orderId":2001,"amount":300.01}
                            """))
                    .andExpect(status().isConflict());          
    }

    @Test
    void charge_returns400_whenAmountIsNegative() throws Exception {
        mockMvc.perform(post("/api/payments")
                    .with(jwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"orderId":2001,"amount":-5}
                            """))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.amount").exists());

        verifyNoInteractions(service);
    }

    @Test
    void charge_returns400_whenAmountHasThreeDecimals() throws Exception {
        mockMvc.perform(post("/api/payments")
                    .with(jwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"orderId":2001,"amount":10.999}
                            """))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.amount").exists());

        verifyNoInteractions(service);
    }

    @Test
    void charge_returns400_whenAmountIsMissing() throws Exception {
        mockMvc.perform(post("/api/payments")
                    .with(jwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"orderId":2001}
                            """))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.amount").exists());

        verifyNoInteractions(service);
    }

    @Test
    void charge_returns401_whenNoToken() throws Exception {
        mockMvc.perform(post("/api/payments")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"orderId":2001,"amount":499.00}
                            """))
                    .andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    /*-------GET--------*/
    @Test
    void getByOrderId_returns200_whenFound() throws Exception {
        when(service.getByOrderId(2001L))
            .thenReturn(new PaymentResponse(1L, 2001L, new BigDecimal("499.00"),
                    PaymentStatus.COMPLETED, Instant.now()));

        mockMvc.perform(get("/api/payments/2001").with(jwt()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.orderId").value(2001))
                    .andExpect(jsonPath("$.amount").value(499.00))
                    .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void getByOrderId_returns404_whenNoPaymentExists() throws Exception {
        when(service.getByOrderId(9999L)).thenThrow(new PaymentNotFoundException(9999L));

        mockMvc.perform(get("/api/payments/9999").with(jwt()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.title").value("Payment not found"));
    }

    /*-------REFUND--------*/
    @Test
    void refund_returns200_whenRefunded() throws Exception {
        when(service.refund(2001L))
            .thenReturn(new PaymentResponse(1L, 2001L, new BigDecimal("499.00"),
                    PaymentStatus.REFUNDED, Instant.now()));

        mockMvc.perform(post("/api/payments/2001/refund").with(jwt()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.orderId").value(2001))
                    .andExpect(jsonPath("$.status").value("REFUNDED"));
    }

    @Test
    void refund_returns409_whenPaymentWasDeclined() throws Exception {
        when(service.refund(2003L)).thenThrow(new PaymentNotRefundableException(2003L));

        mockMvc.perform(post("/api/payments/2003/refund").with(jwt()))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.title").value("Payment not refundable"));
    }

    @Test
    void refund_returns404_whenNoPaymentExists() throws Exception {
        when(service.refund(9999L)).thenThrow(new PaymentNotFoundException(9999L));

        mockMvc.perform(post("/api/payments/9999/refund").with(jwt()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.title").value("Payment not found"));
    }
}

package com.dprudhvi.shopstream.inventory.controller;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.dprudhvi.shopstream.inventory.config.AuthnConfig;
import com.dprudhvi.shopstream.inventory.config.SecurityConfig;
import com.dprudhvi.shopstream.inventory.dto.ReservationResponse;
import com.dprudhvi.shopstream.inventory.dto.StockResponse;
import com.dprudhvi.shopstream.inventory.entity.ReservationStatus;
import com.dprudhvi.shopstream.inventory.exception.InsufficientStockException;
import com.dprudhvi.shopstream.inventory.exception.ReservationNotFoundException;
import com.dprudhvi.shopstream.inventory.exception.StockNotFoundException;
import com.dprudhvi.shopstream.inventory.service.InventoryService;

@WebMvcTest(InventoryController.class)
@Import({SecurityConfig.class, AuthnConfig.class})
public class InventoryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private InventoryService inventoryService;

    private static final String STOCK_BODY = "{\"quantity\":5}";
    private static final String RESERVE_BODY = "{\"orderId\":1,\"productId\":10,\"quantity\":2}";

    // ---------- security ----------

    @Test
    void setStock_returns401_whenNoToken() throws Exception {
        mockMvc.perform(put("/api/inventory/10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(STOCK_BODY))
                .andExpect(status().isUnauthorized());

        // the request never reached the controller
        verifyNoInteractions(inventoryService);
    }

    // ---------- PUT /api/inventory/{productId} ----------

    @Test
    void setStock_returns200_withBody() throws Exception {
        when(inventoryService.setStock(10L, 5)).thenReturn(new StockResponse(10L, 5));

        mockMvc.perform(put("/api/inventory/10")
                        .with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(STOCK_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId").value(10))
                .andExpect(jsonPath("$.quantity").value(5));
    }

    @Test
    void setStock_returns400_whenQuantityNegative() throws Exception {
        mockMvc.perform(put("/api/inventory/10")
                        .with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.quantity").exists());

        verifyNoInteractions(inventoryService);
    }

    // ---------- POST /api/inventory/reservations ----------

    @Test
    void reserve_returns201_withBody() throws Exception {
        when(inventoryService.reserve(1L, 10L, 2)).thenReturn(reservation(ReservationStatus.RESERVED));

        mockMvc.perform(post("/api/inventory/reservations")
                        .with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(RESERVE_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.orderId").value(1))
                .andExpect(jsonPath("$.productId").value(10))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.status").value("RESERVED"));
    }

    @Test
    void reserve_returns400_whenFieldsMissing() throws Exception {
        mockMvc.perform(post("/api/inventory/reservations")
                        .with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":10}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.orderId").exists())
                .andExpect(jsonPath("$.errors.quantity").exists());

        verifyNoInteractions(inventoryService);
    }

    @Test
    void reserve_returns409_whenInsufficientStock() throws Exception {
        when(inventoryService.reserve(anyLong(), anyLong(), anyInt()))
                .thenThrow(new InsufficientStockException(10L, 2, 1));

        mockMvc.perform(post("/api/inventory/reservations")
                        .with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(RESERVE_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Insufficient Stock"));
    }

    @Test
    void reserve_returns404_whenStockNotFound() throws Exception {
        when(inventoryService.reserve(anyLong(), anyLong(), anyInt()))
                .thenThrow(new StockNotFoundException(10L));

        mockMvc.perform(post("/api/inventory/reservations")
                        .with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(RESERVE_BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("StockItem Not Found"));
    }

    // ---------- DELETE /api/inventory/reservations/{orderId}/{productId} ----------

    @Test
    void release_returns204() throws Exception {
        mockMvc.perform(delete("/api/inventory/reservations/1/10").with(jwt()))
                .andExpect(status().isNoContent());

        verify(inventoryService).release(1L, 10L);
    }

    @Test
    void release_returns404_whenReservationNotFound() throws Exception {
        // release returns void, so when(...) can't wrap it: use doThrow(...).when(...)
        doThrow(new ReservationNotFoundException(1L, 10L)).when(inventoryService).release(1L, 10L);

        mockMvc.perform(delete("/api/inventory/reservations/1/10").with(jwt()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Reservation Not Found"));
    }

    // ---------- helpers ----------

    private ReservationResponse reservation(ReservationStatus status) {
        return new ReservationResponse(1L, 1L, 10L, 2, status, Instant.parse("2026-12-17T10:00:00Z"));
    }
}

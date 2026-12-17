package com.dprudhvi.shopstream.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.dprudhvi.shopstream.inventory.entity.Reservation;
import com.dprudhvi.shopstream.inventory.entity.ReservationStatus;
import com.dprudhvi.shopstream.inventory.entity.StockItem;
import com.dprudhvi.shopstream.inventory.repository.ReservationRepository;
import com.dprudhvi.shopstream.inventory.repository.StockItemRepository;
import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.jwk.source.ImmutableSecret;

/**
 * Runs the whole app against a real Postgres in Docker: Flyway, Hibernate, the
 * database constraints and the real JWT check. The tests share one container,
 * so each one uses its own product and order ids.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class InventoryIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    private static final String ISSUER = "shopstream-user-service";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StockItemRepository stockItemRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Value("${app.jwt.secret}")
    private String secret;

    // ---------- the business rules, end to end ----------

    @Test
    void reserveTwice_takesStockOnce_andReleaseTwice_restoresOnce() throws Exception {
        String token = token(secret, ISSUER);
        setStock(101L, 5, token);

        String first = reserve(1001L, 101L, 2, token)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RESERVED"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())   // filled by the database
                .andReturn().getResponse().getContentAsString();

        String second = reserve(1001L, 101L, 2, token)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        Integer firstId = JsonPath.read(first, "$.id");
        Integer secondId = JsonPath.read(second, "$.id");
        assertEquals(firstId, secondId);
        assertEquals(3, stockOf(101L));

        release(1001L, 101L, token);
        release(1001L, 101L, token);

        assertEquals(5, stockOf(101L));
        Reservation saved = reservationRepository.findByOrderIdAndProductId(1001L, 101L).orElseThrow();
        assertEquals(ReservationStatus.RELEASED, saved.getStatus());
        assertEquals(2, saved.getQuantity());
    }

    @Test
    void reserve_returns409_andChangesNothing_whenNotEnoughStock() throws Exception {
        String token = token(secret, ISSUER);
        setStock(102L, 1, token);

        reserve(1002L, 102L, 2, token)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Insufficient Stock"));

        assertEquals(1, stockOf(102L));
        assertTrue(reservationRepository.findByOrderIdAndProductId(1002L, 102L).isEmpty());
    }

    // ---------- what only a real database can prove ----------

    @Test
    void database_rejectsSecondReservation_forSameOrderAndProduct() {
        reservationRepository.saveAndFlush(newReservation(1003L, 103L));

        // UNIQUE (order_id, product_id) in V1 is the real idempotency guarantee
        assertThrows(DataIntegrityViolationException.class,
                () -> reservationRepository.saveAndFlush(newReservation(1003L, 103L)));
    }

    @Test
    void database_rejectsNegativeStock() {
        StockItem item = new StockItem();
        item.setProductId(104L);
        item.setQuantity(-1);

        // CHECK (available_quantity >= 0) holds even if the Java code had a bug
        assertThrows(DataIntegrityViolationException.class, () -> stockItemRepository.saveAndFlush(item));
    }

    @Test
    void staleUpdate_isRejected_byVersionColumn() {
        StockItem item = new StockItem();
        item.setProductId(105L);
        item.setQuantity(5);
        stockItemRepository.saveAndFlush(item);

        // two separate reads of the same row, both at version 0
        StockItem first = stockItemRepository.findById(105L).orElseThrow();
        StockItem stale = stockItemRepository.findById(105L).orElseThrow();

        first.setQuantity(4);
        stockItemRepository.saveAndFlush(first);   // row moves to version 1

        stale.setQuantity(3);
        assertThrows(OptimisticLockingFailureException.class, () -> stockItemRepository.saveAndFlush(stale));
        assertEquals(4, stockOf(105L));
    }

    // ---------- the real JWT check (no jwt() shortcut here) ----------

    @Test
    void request_returns401_withoutToken() throws Exception {
        mockMvc.perform(put("/api/inventory/106")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":5}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void request_returns401_whenTokenSignedWithDifferentSecret() throws Exception {
        String forged = token("a-completely-different-secret-at-least-32-bytes", ISSUER);

        mockMvc.perform(put("/api/inventory/106")
                        .header("Authorization", "Bearer " + forged)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":5}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void request_returns401_whenTokenHasWrongIssuer() throws Exception {
        String wrongIssuer = token(secret, "someone-else");

        mockMvc.perform(put("/api/inventory/106")
                        .header("Authorization", "Bearer " + wrongIssuer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":5}"))
                .andExpect(status().isUnauthorized());
    }

    // ---------- helpers ----------

    /** Signs a token the same way user-service's TokenService does. */
    private String token(String signingSecret, String issuer) {
        SecretKeySpec key = new SecretKeySpec(signingSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .issuedAt(now)
                .expiresAt(now.plus(5, ChronoUnit.MINUTES))
                .subject("integration@test.dev")
                .claim("roles", List.of("ROLE_USER"))
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    private void setStock(Long productId, int quantity, String token) throws Exception {
        mockMvc.perform(put("/api/inventory/{productId}", productId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":" + quantity + "}"))
                .andExpect(status().isOk());
    }

    private ResultActions reserve(Long orderId, Long productId, int quantity, String token)
            throws Exception {
        return mockMvc.perform(post("/api/inventory/reservations")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\":" + orderId + ",\"productId\":" + productId + ",\"quantity\":" + quantity + "}"));
    }

    private void release(Long orderId, Long productId, String token) throws Exception {
        mockMvc.perform(delete("/api/inventory/reservations/{orderId}/{productId}", orderId, productId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());
    }

    private Integer stockOf(Long productId) {
        return stockItemRepository.findById(productId).orElseThrow().getQuantity();
    }

    private Reservation newReservation(Long orderId, Long productId) {
        Reservation reservation = new Reservation();
        reservation.setOrderId(orderId);
        reservation.setProductId(productId);
        reservation.setQuantity(1);
        reservation.setStatus(ReservationStatus.RESERVED);
        return reservation;
    }
}

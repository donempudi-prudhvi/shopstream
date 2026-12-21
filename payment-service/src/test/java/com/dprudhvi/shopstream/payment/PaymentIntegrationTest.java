package com.dprudhvi.shopstream.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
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

import com.dprudhvi.shopstream.payment.entity.Payment;
import com.dprudhvi.shopstream.payment.entity.PaymentStatus;
import com.dprudhvi.shopstream.payment.repository.PaymentRepository;
import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.jwk.source.ImmutableSecret;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
public class PaymentIntegrationTest {
    
    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    private  static final String ISSUER = "shopstream-user-service";

    @Autowired 
    private MockMvc mockMvc;
    
    @Autowired
    private PaymentRepository repository;

    @Value("${app.jwt.secret}")
    private String secret;

    /*-------THE BUSINESS RULES, END TO END--------*/

    @Test
    void chargeTwice_savesOnePayment_andRefundTwice_refundsOnce() throws Exception {
        String token = token(secret, ISSUER);

        String first = charge(3001L, "499.00", token)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())   // filled by the database
                .andReturn().getResponse().getContentAsString();

        // a retry with the same amount returns the original payment
        String second = charge(3001L, "499.0", token)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        Integer firstId = JsonPath.read(first, "$.id");
        Integer secondId = JsonPath.read(second, "$.id");
        assertEquals(firstId, secondId);

        mockMvc.perform(get("/api/payments/3001").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(firstId))
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        refund(3001L, token).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REFUNDED"));
        refund(3001L, token).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REFUNDED"));

        Payment saved = repository.findByOrderId(3001L).orElseThrow();
        assertEquals(PaymentStatus.REFUNDED, saved.getStatus());
        assertEquals(1L, saved.getVersion());   // only the first refund updated the row
    }

    @Test
    void charge_returns409_andKeepsOriginalAmount_whenAmountDiffers() throws Exception {
        String token = token(secret, ISSUER);
        charge(3002L, "499.00", token).andExpect(status().isCreated());

        charge(3002L, "500.00", token)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Amount paid does not match with the order"));

        Payment saved = repository.findByOrderId(3002L).orElseThrow();
        assertEquals(new BigDecimal("499.00"), saved.getAmount());
    }

    @Test
    void refund_returns409_andStaysDeclined_whenPaymentWasDeclined() throws Exception {
        String token = token(secret, ISSUER);
        charge(3003L, "10000.01", token)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DECLINED"));

        refund(3003L, token)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Payment not refundable"));

        Payment saved = repository.findByOrderId(3003L).orElseThrow();
        assertEquals(PaymentStatus.DECLINED, saved.getStatus());
    }

    /*-------WHAT ONLY A REAL DATABASE CAN PROVE--------*/

    @Test
    void database_rejectsSecondPayment_forSameOrder() {
        repository.saveAndFlush(newPayment(3004L, "499.00"));

        // straight to the repository, because the service would never let this through
        DataIntegrityViolationException ex = assertThrows(DataIntegrityViolationException.class,
                () -> repository.saveAndFlush(newPayment(3004L, "499.00")));
        assertTrue(ex.getMessage().contains("payment_order_id_key"));   // the UNIQUE in V1
    }

    @Test
    void database_rejectsNegativeAmount() {
        DataIntegrityViolationException ex = assertThrows(DataIntegrityViolationException.class,
                () -> repository.saveAndFlush(newPayment(3005L, "-1.00")));
        assertTrue(ex.getMessage().contains("payment_amount_check"));   // the CHECK in V1
    }

    /*-------THE REAL JWT CHECK (no jwt() shortcut here)--------*/

    @Test
    void charge_returns401_whenTokenSignedWithDifferentSecret() throws Exception {
        String forged = token("a-completely-different-secret-at-least-32-bytes", ISSUER);

        charge(3006L, "499.00", forged).andExpect(status().isUnauthorized());

        assertTrue(repository.findByOrderId(3006L).isEmpty());
    }

    @Test
    void charge_returns401_whenTokenHasWrongIssuer() throws Exception {
        String wrongIssuer = token(secret, "someone-else");

        charge(3007L, "499.00", wrongIssuer).andExpect(status().isUnauthorized());

        assertTrue(repository.findByOrderId(3007L).isEmpty());
    }

    /*-------HELPERS--------*/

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

    private ResultActions charge(Long orderId, String amount, String token) throws Exception {
        return mockMvc.perform(post("/api/payments")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\":" + orderId + ",\"amount\":" + amount + "}"));
    }

    private ResultActions refund(Long orderId, String token) throws Exception {
        return mockMvc.perform(post("/api/payments/{orderId}/refund", orderId)
                .header("Authorization", "Bearer " + token));
    }

    private Payment newPayment(Long orderId, String amount) {
        Payment payment = new Payment();
        payment.setOrderId(orderId);
        payment.setAmount(new BigDecimal(amount));
        payment.setStatus(PaymentStatus.COMPLETED);
        return payment;
    }
}

package com.dprudhvi.shopstream.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.dprudhvi.shopstream.order.client.CatalogClient;
import com.dprudhvi.shopstream.order.client.InventoryClient;
import com.dprudhvi.shopstream.order.client.PaymentClient;
import com.dprudhvi.shopstream.order.client.dto.PaymentResponse;
import com.dprudhvi.shopstream.order.client.dto.ProductResponse;
import com.dprudhvi.shopstream.order.client.dto.ReservationRequest;
import com.dprudhvi.shopstream.order.client.entity.PaymentStatus;
import com.dprudhvi.shopstream.order.entity.Order;
import com.dprudhvi.shopstream.order.entity.OrderItem;
import com.dprudhvi.shopstream.order.entity.OrderStatus;
import com.dprudhvi.shopstream.order.exception.PaymentNotFoundException;
import com.dprudhvi.shopstream.order.exception.StockUnavailableException;
import com.dprudhvi.shopstream.order.repository.OrderRepository;
import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.jwk.source.ImmutableSecret;

/**
 * The real application with a real Postgres and real JWTs. Only the three clients are fake,
 * so the other services don't have to be running.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
public class OrderIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    private static final String ISSUER = "shopstream-user-service";
    private static final String EMAIL = "a@b.com";
    private static final String TWO_ITEMS = """
            {"items":[{"productId":10,"quantity":2},{"productId":20,"quantity":3}]}
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrderRepository repository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private CatalogClient catalogClient;

    @MockitoBean
    private InventoryClient inventoryClient;

    @MockitoBean
    private PaymentClient paymentClient;

    @Value("${app.jwt.secret}")
    private String secret;

    /** All tests share one database, so each starts with it empty. */
    @BeforeEach
    void setUp() {
        repository.deleteAll();
        when(catalogClient.getProduct(10L)).thenReturn(new ProductResponse(10L, "Keyboard", new BigDecimal("100.00")));
        when(catalogClient.getProduct(20L)).thenReturn(new ProductResponse(20L, "Mouse", new BigDecimal("50.00")));
    }

    /*-------THE SAGA, SAVED FOR REAL--------*/

    @Test
    void confirmedOrder_isSavedWithItsItems_andItsOwnerCanReadItBack() throws Exception {
        givenPaymentReturns(PaymentStatus.COMPLETED);
        String token = token(secret, ISSUER, EMAIL);

        String body = placeOrder(TWO_ITEMS, token)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andReturn().getResponse().getContentAsString();
        Integer id = JsonPath.read(body, "$.id");

        // a separate request, so all of this comes from the database
        getOrder(id, token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.amount").value(350.00))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.createdAt").isNotEmpty());   // filled by the database

        // the customer's own token is passed on to the other services
        verify(paymentClient).chargePayment(any(), eq(token));
    }

    @Test
    void cancelledOrder_isSaved_whenStockIsUnavailable() throws Exception {
        when(inventoryClient.reserveStock(any(), any())).thenThrow(new StockUnavailableException(10L));

        placeOrder(TWO_ITEMS, token(secret, ISSUER, EMAIL))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertEquals(OrderStatus.CANCELLED, onlyOrder().getStatus());
        verifyNoInteractions(paymentClient);
    }

    @Test
    void order_isAlreadySavedAsPending_andNoTransactionIsOpen_whenInventoryIsCalled() throws Exception {
        givenPaymentReturns(PaymentStatus.COMPLETED);
        List<OrderStatus> savedStatus = new ArrayList<>();
        List<Boolean> transactionOpen = new ArrayList<>();
        // look around at the exact moment order-service calls inventory
        when(inventoryClient.reserveStock(any(), any())).thenAnswer(call -> {
            ReservationRequest request = call.getArgument(0);
            transactionOpen.add(TransactionSynchronizationManager.isActualTransactionActive());
            savedStatus.add(repository.findById(request.orderId()).orElseThrow().getStatus());
            return null;
        });

        placeOrder(TWO_ITEMS, token(secret, ISSUER, EMAIL)).andExpect(status().isCreated());

        assertEquals(List.of(OrderStatus.PENDING, OrderStatus.PENDING), savedStatus);
        assertEquals(List.of(false, false), transactionOpen);   // fails if placeOrder ever gets @Transactional
    }

    /*-------SETTLE--------*/

    /** Fails without @EntityGraph on the repository: settle has no transaction, so lazy items can't be loaded. */
    @Test
    void settle_cancelsAnOldPendingOrder_andReleasesItsItems_whenNoPaymentExists() throws Exception {
        Long id = repository.save(newOrder(10L)).getId();
        makeTenMinutesOld(id);
        String token = token(secret, ISSUER, EMAIL);
        when(paymentClient.getPayment(id, token)).thenThrow(new PaymentNotFoundException(id));

        mockMvc.perform(post("/api/orders/{id}/settle", id).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        verify(inventoryClient).releaseStock(id, 10L, token);
        // a separate request, so this comes from the database
        getOrder(id.intValue(), token)
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.items.length()").value(1));
    }

    /*-------OWNERSHIP--------*/

    @Test
    void getOrder_returns404_forAnotherCustomer() throws Exception {
        Integer id = repository.save(newOrder(10L)).getId().intValue();

        getOrder(id, token(secret, ISSUER, EMAIL)).andExpect(status().isOk());
        getOrder(id, token(secret, ISSUER, "someone@else.com")).andExpect(status().isNotFound());
    }

    /*-------WHAT ONLY A REAL DATABASE CAN PROVE--------*/

    @Test
    void placeOrder_returns409_andSavesNothing_whenAProductIsListedTwice() throws Exception {
        placeOrder("""
                {"items":[{"productId":10,"quantity":1},{"productId":10,"quantity":1}]}
                """, token(secret, ISSUER, EMAIL))
                .andExpect(status().isConflict());

        assertEquals(0, repository.count());   // the order row was rolled back along with its items
        verifyNoInteractions(inventoryClient, paymentClient);
    }

    @Test
    void database_rejectsZeroQuantity() {
        Order order = newOrder(10L);
        order.getItems().get(0).setQuantity(0);

        DataIntegrityViolationException ex = assertThrows(DataIntegrityViolationException.class,
                () -> repository.saveAndFlush(order));
        assertTrue(ex.getMessage().contains("order_item_quantity_check"));   // the CHECK in V1
    }

    /*-------THE REAL JWT CHECK (no jwt() shortcut here)--------*/

    @Test
    void placeOrder_returns401_whenTokenSignedWithDifferentSecret() throws Exception {
        String forged = token("a-completely-different-secret-at-least-32-bytes", ISSUER, EMAIL);

        placeOrder(TWO_ITEMS, forged).andExpect(status().isUnauthorized());

        assertEquals(0, repository.count());
    }

    @Test
    void placeOrder_returns401_whenTokenHasWrongIssuer() throws Exception {
        placeOrder(TWO_ITEMS, token(secret, "someone-else", EMAIL)).andExpect(status().isUnauthorized());

        assertEquals(0, repository.count());
    }
    @Test
    void createdAt_isTheRealTime() {
        Long id = repository.save(newOrder(10L)).getId();

        Instant createdAt = repository.findById(id).orElseThrow().getCreatedAt();

        assertTrue(Duration.between(createdAt, Instant.now()).abs().toMinutes() < 1);
    }

    /*-------HELPERS--------*/

    /** Signs a token the same way user-service's TokenService does. */
    private String token(String signingSecret, String issuer, String email) {
        SecretKeySpec key = new SecretKeySpec(signingSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .issuedAt(now)
                .expiresAt(now.plus(5, ChronoUnit.MINUTES))
                .subject(email)
                .claim("roles", List.of("ROLE_USER"))
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    private ResultActions placeOrder(String body, String token) throws Exception {
        return mockMvc.perform(post("/api/orders")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions getOrder(Integer id, String token) throws Exception {
        return mockMvc.perform(get("/api/orders/{id}", id).header("Authorization", "Bearer " + token));
    }

    /** Plain SQL, because created_at is updatable = false and Hibernate would ignore the change. */
    private void makeTenMinutesOld(Long orderId) {
        jdbcTemplate.update("UPDATE orders SET created_at = now() - interval '10 minutes' WHERE id = ?", orderId);
    }

    private void givenPaymentReturns(PaymentStatus status) {
        when(paymentClient.chargePayment(any(), any()))
                .thenReturn(new PaymentResponse(1L, 1L, new BigDecimal("350.00"), status, Instant.now()));
    }

    private Order onlyOrder() {
        List<Order> orders = repository.findAll();
        assertEquals(1, orders.size());
        return orders.get(0);
    }

    private Order newOrder(Long productId) {
        OrderItem item = new OrderItem();
        item.setProductId(productId);
        item.setQuantity(1);
        item.setUnitPrice(new BigDecimal("100.00"));
        Order order = new Order();
        order.setCustomerEmail(EMAIL);
        order.setStatus(OrderStatus.PENDING);
        order.setTotalAmount(new BigDecimal("100.00"));
        order.addItem(item);
        return order;
    }
}

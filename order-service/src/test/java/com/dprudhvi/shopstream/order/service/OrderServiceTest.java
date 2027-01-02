package com.dprudhvi.shopstream.order.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.dprudhvi.shopstream.order.client.CatalogClient;
import com.dprudhvi.shopstream.order.client.InventoryClient;
import com.dprudhvi.shopstream.order.client.PaymentGateway;
import com.dprudhvi.shopstream.order.client.dto.PaymentRequest;
import com.dprudhvi.shopstream.order.client.dto.PaymentResponse;
import com.dprudhvi.shopstream.order.client.dto.ProductResponse;
import com.dprudhvi.shopstream.order.client.dto.ReservationRequest;
import com.dprudhvi.shopstream.order.client.dto.ReservationResponse;
import com.dprudhvi.shopstream.order.client.entity.PaymentStatus;
import com.dprudhvi.shopstream.order.client.entity.ReservationStatus;
import com.dprudhvi.shopstream.order.dto.OrderItemRequest;
import com.dprudhvi.shopstream.order.dto.OrderRequest;
import com.dprudhvi.shopstream.order.dto.OrderResponse;
import com.dprudhvi.shopstream.order.entity.Order;
import com.dprudhvi.shopstream.order.entity.OrderItem;
import com.dprudhvi.shopstream.order.entity.OrderStatus;
import com.dprudhvi.shopstream.order.exception.OrderNotFoundException;
import com.dprudhvi.shopstream.order.exception.PaymentNotFoundException;
import com.dprudhvi.shopstream.order.exception.PaymentRejectedException;
import com.dprudhvi.shopstream.order.exception.ProductNotFoundException;
import com.dprudhvi.shopstream.order.exception.RemoteServiceException;
import com.dprudhvi.shopstream.order.exception.StockUnavailableException;
import com.dprudhvi.shopstream.order.repository.OrderRepository;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;

/**
 * Every test places the same order: 2 keyboards at 100.00 and 3 mice at 50.00, so 350.00 in total.
 */
@ExtendWith(MockitoExtension.class)
public class OrderServiceTest {

    private static final Long ORDER_ID = 1L;
    private static final Long KEYBOARD = 10L;
    private static final Long MOUSE = 20L;
    private static final String EMAIL = "a@b.com";
    private static final String TOKEN = "token";
    private static final Duration OLD = Duration.ofMinutes(10);   // settle only touches orders older than 5 minutes

    private static final OrderRequest REQUEST = new OrderRequest(List.of(
            new OrderItemRequest(KEYBOARD, 2),
            new OrderItemRequest(MOUSE, 3)));

    private static final ReservationRequest RESERVE_KEYBOARD = new ReservationRequest(ORDER_ID, KEYBOARD, 2);
    private static final ReservationRequest RESERVE_MOUSE = new ReservationRequest(ORDER_ID, MOUSE, 3);
    private static final PaymentRequest CHARGE = new PaymentRequest(ORDER_ID, new BigDecimal("350.00"));

    @Mock
    private CatalogClient catalogClient;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private InventoryClient inventoryClient;

    @Mock
    private PaymentGateway paymentGateway;

    @Mock 
    private OrderFinisher orderFinisher;

    @InjectMocks
    private OrderService service;

    /*-------THE HAPPY PATH--------*/

    @Test
    void placeOrder_isConfirmed_whenStockAndPaymentSucceed() {
        givenProductsExist();
        givenOrderIsSaved();
        givenStockIsReserved();
        when(paymentGateway.charge(CHARGE, TOKEN)).thenReturn(payment(PaymentStatus.COMPLETED));

        OrderResponse response = service.placeOrder(REQUEST, EMAIL, TOKEN);

        assertEquals(OrderStatus.CONFIRMED, response.status());
        assertEquals(new BigDecimal("350.00"), response.amount());   // two items, or a wrong total can go unnoticed
        assertEquals(2, response.items().size());
        assertEquals(new BigDecimal("100.00"), response.items().get(0).unitPrice());   // the price comes from catalog
        verify(inventoryClient, never()).releaseStock(any(), any(), any());
    }

    /*-------STOCK FAILS: undo and cancel, never charge--------*/

    @Test
    void placeOrder_isCancelled_andNeverCharges_whenStockIsUnavailable() {
        givenProductsExist();
        givenOrderIsSaved();
        when(inventoryClient.reserveStock(RESERVE_KEYBOARD, TOKEN)).thenReturn(reserved());
        when(inventoryClient.reserveStock(RESERVE_MOUSE, TOKEN)).thenThrow(new StockUnavailableException(MOUSE));

        OrderResponse response = service.placeOrder(REQUEST, EMAIL, TOKEN);

        assertEquals(OrderStatus.CANCELLED, response.status());
        verify(inventoryClient).releaseStock(ORDER_ID, KEYBOARD, TOKEN);
        verifyNoInteractions(paymentGateway);
    }

    @Test
    void placeOrder_releasesTheItemThatTimedOut_becauseItMayHaveBeenReserved() {
        givenProductsExist();
        givenOrderIsSaved();
        when(inventoryClient.reserveStock(RESERVE_KEYBOARD, TOKEN)).thenReturn(reserved());
        when(inventoryClient.reserveStock(RESERVE_MOUSE, TOKEN)).thenThrow(timeout("inventory-service"));

        OrderResponse response = service.placeOrder(REQUEST, EMAIL, TOKEN);

        assertEquals(OrderStatus.CANCELLED, response.status());
        verify(inventoryClient).releaseStock(ORDER_ID, KEYBOARD, TOKEN);
        verify(inventoryClient).releaseStock(ORDER_ID, MOUSE, TOKEN);   // the one we never heard back about
        verifyNoInteractions(paymentGateway);
    }

    @Test
    void placeOrder_doesNotReserveTheRest_whenTheFirstItemFails() {
        givenProductsExist();
        givenOrderIsSaved();
        when(inventoryClient.reserveStock(RESERVE_KEYBOARD, TOKEN)).thenThrow(new StockUnavailableException(KEYBOARD));

        OrderResponse response = service.placeOrder(REQUEST, EMAIL, TOKEN);

        assertEquals(OrderStatus.CANCELLED, response.status());
        verify(inventoryClient, never()).reserveStock(RESERVE_MOUSE, TOKEN);
        verify(inventoryClient, never()).releaseStock(ORDER_ID, MOUSE, TOKEN);   // never tried, so nothing to undo
        verifyNoInteractions(paymentGateway);
    }

    @Test
    void placeOrder_stillReleasesTheOthers_whenOneReleaseFails() {
        givenProductsExist();
        givenOrderIsSaved();
        when(inventoryClient.reserveStock(RESERVE_KEYBOARD, TOKEN)).thenReturn(reserved());
        when(inventoryClient.reserveStock(RESERVE_MOUSE, TOKEN)).thenThrow(timeout("inventory-service"));
        // releaseStock is void, so it has to be doThrow(...).when(...) and not when(...).thenThrow(...)
        doThrow(timeout("inventory-service")).when(inventoryClient).releaseStock(ORDER_ID, KEYBOARD, TOKEN);

        OrderResponse response = service.placeOrder(REQUEST, EMAIL, TOKEN);

        assertEquals(OrderStatus.CANCELLED, response.status());
        verify(inventoryClient).releaseStock(ORDER_ID, MOUSE, TOKEN);
    }

    /*-------PAYMENT FAILS: a clear "no" is undone, a "don't know" is left alone--------*/

    @Test
    void placeOrder_isCancelled_andReleasesEverything_whenPaymentIsDeclined() {
        givenProductsExist();
        givenOrderIsSaved();
        givenStockIsReserved();
        when(paymentGateway.charge(CHARGE, TOKEN)).thenReturn(payment(PaymentStatus.DECLINED));

        OrderResponse response = service.placeOrder(REQUEST, EMAIL, TOKEN);

        assertEquals(OrderStatus.CANCELLED, response.status());
        verify(inventoryClient).releaseStock(ORDER_ID, KEYBOARD, TOKEN);
        verify(inventoryClient).releaseStock(ORDER_ID, MOUSE, TOKEN);
    }
    
    @Test
    void placeOrder_isCancelled_andReleasesEverything_whenCircuitIsOpen() {
        
        givenProductsExist();
        givenOrderIsSaved();
        givenStockIsReserved();
        when(paymentGateway.charge(CHARGE, TOKEN)).thenThrow(
        CallNotPermittedException.createCallNotPermittedException(CircuitBreaker.ofDefaults("payment")));
        OrderResponse response = service.placeOrder(REQUEST, EMAIL, TOKEN);

        assertEquals(OrderStatus.CANCELLED, response.status());
        verify(inventoryClient).releaseStock(ORDER_ID, KEYBOARD, TOKEN);
        verify(inventoryClient).releaseStock(ORDER_ID, MOUSE, TOKEN);
    }

    @Test
    void placeOrder_staysPending_andKeepsTheStock_whenPaymentTimesOut() {
        givenProductsExist();
        givenOrderIsSaved();
        givenStockIsReserved();
        when(paymentGateway.charge(CHARGE, TOKEN)).thenThrow(timeout("payment-service"));

        OrderResponse response = service.placeOrder(REQUEST, EMAIL, TOKEN);

        assertEquals(OrderStatus.PENDING, response.status());
        verify(inventoryClient, never()).releaseStock(any(), any(), any());   // the customer may have paid
    }

    @Test
    void placeOrder_staysPending_andKeepsTheStock_whenPaymentIsRejected() {
        givenProductsExist();
        givenOrderIsSaved();
        givenStockIsReserved();
        when(paymentGateway.charge(CHARGE, TOKEN)).thenThrow(new PaymentRejectedException(ORDER_ID));

        OrderResponse response = service.placeOrder(REQUEST, EMAIL, TOKEN);

        assertEquals(OrderStatus.PENDING, response.status());
        verify(inventoryClient, never()).releaseStock(any(), any(), any());
    }

    /*-------CATALOG FAILS: nothing has started yet--------*/

    @Test
    void placeOrder_savesNothing_whenAProductDoesNotExist() {
        when(catalogClient.getProduct(KEYBOARD)).thenReturn(new ProductResponse(KEYBOARD, "Keyboard", new BigDecimal("100.00")));
        when(catalogClient.getProduct(MOUSE)).thenThrow(new ProductNotFoundException(MOUSE));

        assertThrows(ProductNotFoundException.class, () -> service.placeOrder(REQUEST, EMAIL, TOKEN));

        verifyNoInteractions(orderRepository, inventoryClient, paymentGateway);
    }

    /*-------GET--------*/

    @Test
    void getById_returnsTheOrder_forItsOwner() {
        Order order = new Order();
        order.setId(ORDER_ID);
        order.setStatus(OrderStatus.CONFIRMED);
        order.setTotalAmount(new BigDecimal("100.00"));
        OrderItem item = new OrderItem();
        item.setProductId(KEYBOARD);
        item.setQuantity(1);
        item.setUnitPrice(new BigDecimal("100.00"));
        order.addItem(item);
        when(orderRepository.findByIdAndCustomerEmail(ORDER_ID, EMAIL)).thenReturn(Optional.of(order));

        OrderResponse response = service.getById(ORDER_ID, EMAIL);

        assertEquals(ORDER_ID, response.id());
        assertEquals(OrderStatus.CONFIRMED, response.status());
        assertEquals(KEYBOARD, response.items().get(0).productId());
    }

    @Test
    void getById_throws_whenNoOrderMatchesTheIdAndEmail() {
        when(orderRepository.findByIdAndCustomerEmail(ORDER_ID, EMAIL)).thenReturn(Optional.empty());

        assertThrows(OrderNotFoundException.class, () -> service.getById(ORDER_ID, EMAIL));
    }

    /*-------SETTLE: ask payment-service what happened to an old PENDING order--------*/

    @Test
    void settle_confirmsTheOrder_whenItWasPaid() {
        givenOrderExists(OrderStatus.PENDING, OLD);
        givenOrderIsFinished();
        when(paymentGateway.find(ORDER_ID, TOKEN)).thenReturn(payment(PaymentStatus.COMPLETED));

        OrderResponse response = service.settle(ORDER_ID, EMAIL, TOKEN);

        assertEquals(OrderStatus.CONFIRMED, response.status());
        verify(orderFinisher).finish(any(Order.class));
        verifyNoInteractions(inventoryClient);   // the customer paid, so the stock is theirs
    }

    @Test
    void settle_cancelsAndReleasesEverything_whenPaymentWasDeclined() {
        givenOrderExists(OrderStatus.PENDING, OLD);
        givenOrderIsFinished();
        when(paymentGateway.find(ORDER_ID, TOKEN)).thenReturn(payment(PaymentStatus.DECLINED));

        OrderResponse response = service.settle(ORDER_ID, EMAIL, TOKEN);

        assertEquals(OrderStatus.CANCELLED, response.status());
        verify(orderFinisher).finish(any(Order.class));
        verify(inventoryClient).releaseStock(ORDER_ID, KEYBOARD, TOKEN);
        verify(inventoryClient).releaseStock(ORDER_ID, MOUSE, TOKEN);
    }

    @Test
    void settle_cancelsAndReleasesEverything_whenNoPaymentExists() {
        givenOrderExists(OrderStatus.PENDING, OLD);
        givenOrderIsFinished();
        when(paymentGateway.find(ORDER_ID, TOKEN)).thenThrow(new PaymentNotFoundException(ORDER_ID));

        OrderResponse response = service.settle(ORDER_ID, EMAIL, TOKEN);

        assertEquals(OrderStatus.CANCELLED, response.status());
        verify(orderFinisher).finish(any(Order.class));
        verify(inventoryClient).releaseStock(ORDER_ID, KEYBOARD, TOKEN);
        verify(inventoryClient).releaseStock(ORDER_ID, MOUSE, TOKEN);
    }

    @Test
    void settle_leavesTheOrderPending_whenPaymentServiceDoesNotAnswer() {
        givenOrderExists(OrderStatus.PENDING, OLD);
        when(paymentGateway.find(ORDER_ID, TOKEN)).thenThrow(timeout("payment-service"));

        OrderResponse response = service.settle(ORDER_ID, EMAIL, TOKEN);

        assertEquals(OrderStatus.PENDING, response.status());
        verifyNoInteractions(inventoryClient);
    }

    /** The opposite of placeOrder: only our question was never sent, the earlier charge may have gone through. */
    @Test
    void settle_leavesTheOrderPending_whenCircuitIsOpen() {
        givenOrderExists(OrderStatus.PENDING, OLD);
        when(paymentGateway.find(ORDER_ID, TOKEN)).thenThrow(
                CallNotPermittedException.createCallNotPermittedException(CircuitBreaker.ofDefaults("payment")));

        OrderResponse response = service.settle(ORDER_ID, EMAIL, TOKEN);

        assertEquals(OrderStatus.PENDING, response.status());
        verifyNoInteractions(inventoryClient);
    }

    @Test
    void settle_doesNotAskAboutANewOrder_becauseItMayStillBeCharging() {
        givenOrderExists(OrderStatus.PENDING, Duration.ofMinutes(1));

        OrderResponse response = service.settle(ORDER_ID, EMAIL, TOKEN);

        assertEquals(OrderStatus.PENDING, response.status());
        verifyNoInteractions(paymentGateway, inventoryClient);
    }

    @Test
    void settle_changesNothing_whenTheOrderIsAlreadyFinished() {
        givenOrderExists(OrderStatus.CONFIRMED, OLD);

        OrderResponse response = service.settle(ORDER_ID, EMAIL, TOKEN);

        assertEquals(OrderStatus.CONFIRMED, response.status());
        verifyNoInteractions(paymentGateway, inventoryClient);
    }

    @Test
    void settle_throws_whenNoOrderMatchesTheIdAndEmail() {
        when(orderRepository.findByIdAndCustomerEmail(ORDER_ID, EMAIL)).thenReturn(Optional.empty());

        assertThrows(OrderNotFoundException.class, () -> service.settle(ORDER_ID, EMAIL, TOKEN));

        verifyNoInteractions(paymentGateway, inventoryClient);
    }
   
    private void givenOrderIsFinished() {
    when(orderFinisher.finish(any(Order.class))).thenAnswer(call -> call.getArgument(0));
    }

    /*-------HELPERS--------*/

    private void givenProductsExist() {
        when(catalogClient.getProduct(KEYBOARD)).thenReturn(new ProductResponse(KEYBOARD, "Keyboard", new BigDecimal("100.00")));
        when(catalogClient.getProduct(MOUSE)).thenReturn(new ProductResponse(MOUSE, "Mouse", new BigDecimal("50.00")));
    }

    /** An order that is already in the database, with one keyboard and one mouse. */
    private void givenOrderExists(OrderStatus status, Duration age) {
        Order order = new Order();
        order.setId(ORDER_ID);
        order.setStatus(status);
        order.setTotalAmount(new BigDecimal("150.00"));
        order.setCreatedAt(Instant.now().minus(age));
        order.addItem(item(KEYBOARD, "100.00"));
        order.addItem(item(MOUSE, "50.00"));
        when(orderRepository.findByIdAndCustomerEmail(ORDER_ID, EMAIL)).thenReturn(Optional.of(order));
    }

    private OrderItem item(Long productId, String price) {
        OrderItem item = new OrderItem();
        item.setProductId(productId);
        item.setQuantity(1);
        item.setUnitPrice(new BigDecimal(price));
        return item;
    }

    /** Does what the database does: gives the order an id and hands it back. */
    private void givenOrderIsSaved() {
        when(orderRepository.save(any(Order.class))).thenAnswer(call -> {
            Order saved = call.getArgument(0);
            saved.setId(ORDER_ID);
            return saved;
        });
        this.givenOrderIsFinished();
    }

    private void givenStockIsReserved() {
        when(inventoryClient.reserveStock(RESERVE_KEYBOARD, TOKEN)).thenReturn(reserved());
        when(inventoryClient.reserveStock(RESERVE_MOUSE, TOKEN)).thenReturn(reserved());
    }

    /** The service ignores this response: no exception is all it needs. */
    private ReservationResponse reserved() {
        return new ReservationResponse(1L, ORDER_ID, KEYBOARD, 2, ReservationStatus.RESERVED, Instant.now());
    }

    private PaymentResponse payment(PaymentStatus status) {
        return new PaymentResponse(1L, ORDER_ID, new BigDecimal("350.00"), status, Instant.now());
    }

    private RemoteServiceException timeout(String service) {
        return new RemoteServiceException(service, new RuntimeException("timed out"));
    }
}

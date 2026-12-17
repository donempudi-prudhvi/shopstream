package com.dprudhvi.shopstream.inventory.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.dprudhvi.shopstream.inventory.dto.ReservationResponse;
import com.dprudhvi.shopstream.inventory.dto.StockResponse;
import com.dprudhvi.shopstream.inventory.entity.Reservation;
import com.dprudhvi.shopstream.inventory.entity.ReservationStatus;
import com.dprudhvi.shopstream.inventory.entity.StockItem;
import com.dprudhvi.shopstream.inventory.exception.InsufficientStockException;
import com.dprudhvi.shopstream.inventory.exception.ReservationNotFoundException;
import com.dprudhvi.shopstream.inventory.exception.StockNotFoundException;
import com.dprudhvi.shopstream.inventory.repository.ReservationRepository;
import com.dprudhvi.shopstream.inventory.repository.StockItemRepository;

@ExtendWith(MockitoExtension.class)
public class InventoryServiceTest {
    @Mock
    private StockItemRepository stockItemRepository;
    @Mock
    private ReservationRepository reservationRepository;

    @InjectMocks
    private InventoryService inventoryService;

    // ---------- setStock ----------

    @Test
    void setStock_createsNewItem_whenNoneExists(){
        when(this.stockItemRepository.findById(10L)).thenReturn(Optional.empty());
        when(this.stockItemRepository.saveAndFlush(any(StockItem.class))).thenAnswer(inv -> inv.getArgument(0));

        StockResponse response = inventoryService.setStock(10L, 5);

        ArgumentCaptor<StockItem> captor = ArgumentCaptor.forClass(StockItem.class);
        verify(stockItemRepository).saveAndFlush(captor.capture());
        assertEquals(10L, captor.getValue().getProductId());
        assertEquals(5, captor.getValue().getQuantity());

        assertEquals(10L, response.productId());
        assertEquals(5, response.quantity());
    }

    @Test
    void setStock_updatesExistingItem(){
        StockItem existing = stock(10L, 5);
        when(stockItemRepository.findById(10L)).thenReturn(Optional.of(existing));
        when(stockItemRepository.saveAndFlush(any(StockItem.class))).thenAnswer(inv -> inv.getArgument(0));

        StockResponse response = inventoryService.setStock(10L, 20);

        verify(stockItemRepository).saveAndFlush(existing);
        assertEquals(20, existing.getQuantity());
        assertEquals(20, response.quantity());
    }

    // ---------- reserve ----------

    @Test
    void reserve_decrementsStock_andSavesReservation_whenEnoughStock(){
        StockItem stock = stock(10L, 5);
        when(reservationRepository.findByOrderIdAndProductId(1L, 10L)).thenReturn(Optional.empty());
        when(stockItemRepository.findById(10L)).thenReturn(Optional.of(stock));
        when(reservationRepository.saveAndFlush(any(Reservation.class))).thenAnswer(inv -> inv.getArgument(0));

        ReservationResponse response = inventoryService.reserve(1L, 10L, 2);

        assertEquals(3, stock.getQuantity());
        verify(stockItemRepository).saveAndFlush(stock);

        ArgumentCaptor<Reservation> captor = ArgumentCaptor.forClass(Reservation.class);
        verify(reservationRepository).saveAndFlush(captor.capture());
        Reservation saved = captor.getValue();
        assertEquals(1L, saved.getOrderId());
        assertEquals(10L, saved.getProductId());
        assertEquals(2, saved.getQuantity());
        assertEquals(ReservationStatus.RESERVED, saved.getStatus());

        assertEquals(ReservationStatus.RESERVED, response.status());
        assertEquals(2, response.quantity());
    }

    @Test
    void reserve_returnsExisting_withoutTouchingStock_whenAlreadyReserved(){
        Reservation existing = reservation(1L, 10L, 2, ReservationStatus.RESERVED);
        when(reservationRepository.findByOrderIdAndProductId(1L, 10L)).thenReturn(Optional.of(existing));

        ReservationResponse response = inventoryService.reserve(1L, 10L, 2);

        assertEquals(existing.getId(), response.id());
        verifyNoInteractions(stockItemRepository);
        verify(reservationRepository, never()).saveAndFlush(any());
    }

    @Test
    void reserve_throwsInsufficientStock_whenNotEnough(){
        StockItem stock = stock(10L, 1);
        when(reservationRepository.findByOrderIdAndProductId(1L, 10L)).thenReturn(Optional.empty());
        when(stockItemRepository.findById(10L)).thenReturn(Optional.of(stock));

        assertThrows(InsufficientStockException.class, () -> inventoryService.reserve(1L, 10L, 2));

        assertEquals(1, stock.getQuantity());
        verify(stockItemRepository, never()).saveAndFlush(any());
        verify(reservationRepository, never()).saveAndFlush(any());
    }

    @Test
    void reserve_succeeds_whenAskingForExactlyWhatIsAvailable(){
        StockItem stock = stock(10L, 2);
        when(reservationRepository.findByOrderIdAndProductId(1L, 10L)).thenReturn(Optional.empty());
        when(stockItemRepository.findById(10L)).thenReturn(Optional.of(stock));
        when(reservationRepository.saveAndFlush(any(Reservation.class))).thenAnswer(inv -> inv.getArgument(0));

        inventoryService.reserve(1L, 10L, 2);

        assertEquals(0, stock.getQuantity());
    }

    @Test
    void reserve_throwsStockNotFound_whenProductHasNoStock(){
        when(reservationRepository.findByOrderIdAndProductId(1L, 10L)).thenReturn(Optional.empty());
        when(stockItemRepository.findById(10L)).thenReturn(Optional.empty());

        assertThrows(StockNotFoundException.class, () -> inventoryService.reserve(1L, 10L, 2));

        verify(reservationRepository, never()).saveAndFlush(any());
    }

    // ---------- release ----------

    @Test
    void release_restoresStock_andMarksReleased(){
        Reservation reservation = reservation(1L, 10L, 2, ReservationStatus.RESERVED);
        StockItem stock = stock(10L, 3);
        when(reservationRepository.findByOrderIdAndProductId(1L, 10L)).thenReturn(Optional.of(reservation));
        when(stockItemRepository.findById(10L)).thenReturn(Optional.of(stock));

        inventoryService.release(1L, 10L);

        assertEquals(5, stock.getQuantity());
        assertEquals(ReservationStatus.RELEASED, reservation.getStatus());
        // guards the old bug: the reservation's own quantity must not change
        assertEquals(2, reservation.getQuantity());
        verify(stockItemRepository).saveAndFlush(stock);
        verify(reservationRepository).saveAndFlush(reservation);
    }

    @Test
    void release_doesNothing_whenAlreadyReleased(){
        Reservation reservation = reservation(1L, 10L, 2, ReservationStatus.RELEASED);
        when(reservationRepository.findByOrderIdAndProductId(1L, 10L)).thenReturn(Optional.of(reservation));

        inventoryService.release(1L, 10L);

        verifyNoInteractions(stockItemRepository);
        verify(reservationRepository, never()).saveAndFlush(any());
    }

    @Test
    void release_throwsReservationNotFound_whenNoReservation(){
        when(reservationRepository.findByOrderIdAndProductId(1L, 10L)).thenReturn(Optional.empty());

        assertThrows(ReservationNotFoundException.class, () -> inventoryService.release(1L, 10L));

        verifyNoInteractions(stockItemRepository);
    }

    // ---------- helpers ----------

    private StockItem stock(Long productId, Integer quantity) {
        StockItem item = new StockItem();
        item.setProductId(productId);
        item.setQuantity(quantity);
        return item;
    }

    private Reservation reservation(Long orderId, Long productId, Integer quantity, ReservationStatus status){
        Reservation reservation = new Reservation();
        reservation.setId(1L);
        reservation.setOrderId(orderId);
        reservation.setProductId(productId);
        reservation.setQuantity(quantity);
        reservation.setStatus(status);
        return reservation;
    }
}

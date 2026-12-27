package com.dprudhvi.shopstream.inventory.service;

import java.util.Optional;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

@Service
public class InventoryService {

    private final StockItemRepository stockItemRepository;
    private final ReservationRepository reservationRepository;

    public InventoryService(StockItemRepository stockItemRepository, ReservationRepository reservationRepository){
        this.stockItemRepository = stockItemRepository;
        this.reservationRepository = reservationRepository;
    }

    @Transactional
    public StockResponse setStock(Long productId, int quantity){
        StockItem item = this.stockItemRepository.findById(productId).orElseGet(()-> new StockItem());
        item.setProductId(productId);
        item.setQuantity(quantity);
        return toStockResponse(this.stockItemRepository.saveAndFlush(item));
    }
    @Transactional
    @Retryable(includes = OptimisticLockingFailureException.class, maxRetries = 10, delay = 20, jitter = 20)
    public ReservationResponse reserve(Long orderId, Long productId, int quantity){
        Optional<Reservation> existing = this.reservationRepository.findByOrderIdAndProductId(orderId, productId);
        if(existing.isPresent()){
            return  toReservationResponse(existing.get());
        }

        StockItem stock = this.stockItemRepository.findById(productId).orElseThrow(()-> new StockNotFoundException(productId));

        if(stock.getQuantity() < quantity){
            throw new InsufficientStockException(productId, quantity, stock.getQuantity());
        }
        stock.setQuantity(stock.getQuantity() - quantity);
        this.stockItemRepository.saveAndFlush(stock);
        Reservation reservation = new Reservation();
        reservation.setOrderId(orderId);
        reservation.setProductId(productId);
        reservation.setQuantity(quantity);
        reservation.setStatus(ReservationStatus.RESERVED);
        return  toReservationResponse(this.reservationRepository.saveAndFlush(reservation));
    }

    @Transactional
    @Retryable(includes = OptimisticLockingFailureException.class, maxRetries = 10, delay = 20, jitter = 20)
    public void release(Long orderId, Long productId){
        Reservation reservation = this.reservationRepository.findByOrderIdAndProductId(orderId, productId).orElseThrow(()-> new ReservationNotFoundException(orderId, productId));
        
        if(reservation.getStatus() == ReservationStatus.RELEASED){
            return;
        }
        StockItem stock = this.stockItemRepository.findById(productId).orElseThrow(()-> new StockNotFoundException(productId));
        stock.setQuantity(stock.getQuantity()+reservation.getQuantity());
        this.stockItemRepository.saveAndFlush(stock);

        reservation.setStatus(ReservationStatus.RELEASED);
        this.reservationRepository.saveAndFlush(reservation);
    }
    
    private StockResponse toStockResponse(StockItem item){
        return new StockResponse(item.getProductId(), item.getQuantity());   
    }
    private ReservationResponse toReservationResponse(Reservation reservation){
        return new ReservationResponse(reservation.getId(), reservation.getOrderId(), reservation.getProductId(), reservation.getQuantity(), reservation.getStatus(), reservation.getCreatedAt());   
    }
    
}

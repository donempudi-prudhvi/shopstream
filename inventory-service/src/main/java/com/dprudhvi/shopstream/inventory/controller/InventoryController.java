package com.dprudhvi.shopstream.inventory.controller;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.dprudhvi.shopstream.inventory.dto.ReservationRequest;
import com.dprudhvi.shopstream.inventory.dto.ReservationResponse;
import com.dprudhvi.shopstream.inventory.dto.StockRequest;
import com.dprudhvi.shopstream.inventory.dto.StockResponse;
import com.dprudhvi.shopstream.inventory.service.InventoryService;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;


@RestController
@RequestMapping("/api/inventory")
public class InventoryController {
    private final InventoryService service;
    
    InventoryController(InventoryService service){
        this.service = service;
    }

    @PutMapping("/{productId}")
    public ResponseEntity<StockResponse> stockUp(@PathVariable Long productId, @Valid @RequestBody StockRequest request) {
        StockResponse response =  this.service.setStock(productId, request.quantity());
        return ResponseEntity.status(HttpStatus.OK).body(response);
    }
    
    @PostMapping("/reservations")
    public ResponseEntity<ReservationResponse> reserve(@Valid @RequestBody ReservationRequest request){
        ReservationResponse response = this.service.reserve(request.orderId(), request.productId(), request.quantity());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
    
    @DeleteMapping("/reservations/{orderId}/{productId}")
    public ResponseEntity<Void> release(@PathVariable Long orderId, @PathVariable Long productId){
        this.service.release(orderId, productId);
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

}

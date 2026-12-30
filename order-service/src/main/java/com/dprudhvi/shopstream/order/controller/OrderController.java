package com.dprudhvi.shopstream.order.controller;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.dprudhvi.shopstream.order.dto.OrderRequest;
import com.dprudhvi.shopstream.order.dto.OrderResponse;
import com.dprudhvi.shopstream.order.service.OrderService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;



@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService service;

    public OrderController(OrderService service){
            this.service = service;
    }
    @PostMapping
    public ResponseEntity<OrderResponse> placeOrder(@RequestBody @Valid OrderRequest request, @AuthenticationPrincipal Jwt jwt){
        OrderResponse response = service.placeOrder(request,jwt.getSubject() , jwt.getTokenValue());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{id}")
     public ResponseEntity<OrderResponse> getOrderDetails(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt){
       OrderResponse response =  this.service.getById(id, jwt.getSubject());
       return ResponseEntity.status(HttpStatus.OK).body(response);
     }   

     @PostMapping("/{id}/settle")
    public ResponseEntity<OrderResponse> settle(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt){
        OrderResponse response = service.settle(id,jwt.getSubject(), jwt.getTokenValue());
        return ResponseEntity.status(HttpStatus.OK).body(response);
    }
        
    
}

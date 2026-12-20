package com.dprudhvi.shopstream.payment.controller;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.dprudhvi.shopstream.payment.dto.PaymentRequest;
import com.dprudhvi.shopstream.payment.dto.PaymentResponse;
import com.dprudhvi.shopstream.payment.service.PaymentService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;


@RestController
@RequestMapping("/api/payments")
public class PaymentController {
    
    private final PaymentService service;

    public PaymentController(PaymentService service){
        this.service = service;
    }

    @PostMapping()
    public ResponseEntity<PaymentResponse> charge(@RequestBody @Valid PaymentRequest request){
        PaymentResponse response = this.service.charge(request.orderId(), request.amount());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<PaymentResponse> getByOrderId(@PathVariable Long orderId){
        PaymentResponse response = this.service.getByOrderId(orderId);
        return ResponseEntity.status(HttpStatus.OK).body(response);
    }

    @PostMapping("/{orderId}/refund")
    public ResponseEntity<PaymentResponse> refund(@PathVariable Long orderId){
        PaymentResponse response = this.service.refund(orderId);
        return ResponseEntity.status(HttpStatus.OK).body(response);
    }
    
}

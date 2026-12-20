package com.dprudhvi.shopstream.payment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.dprudhvi.shopstream.payment.dto.PaymentResponse;
import com.dprudhvi.shopstream.payment.entity.Payment;
import com.dprudhvi.shopstream.payment.entity.PaymentStatus;
import com.dprudhvi.shopstream.payment.exception.PaymentAmountMismatchException;
import com.dprudhvi.shopstream.payment.repository.PaymentRepository;

@ExtendWith(MockitoExtension.class)
public class PaymentServiceTest {
    @Mock
    private PaymentRepository repository;

    @InjectMocks
    private PaymentService service;

    @Test
    public void newOrder_returnCompleted(){
        when(this.repository.findByOrderId(1L)).thenReturn(Optional.empty());
        when(this.repository.saveAndFlush(any(Payment.class))).thenAnswer(arg -> arg.getArgument(0));
        
        PaymentResponse response = this.service.charge(1L, new BigDecimal("299.00"));

        assertEquals(1L, response.orderId());
        assertEquals(new BigDecimal("299.00"), response.amount());
        assertEquals(PaymentStatus.COMPLETED, response.status());
        verify(this.repository).saveAndFlush(any(Payment.class));
    }

    @Test
    public void newOrder_declinedAbove10000(){
        when(this.repository.findByOrderId(1L)).thenReturn(Optional.empty());
        when(this.repository.saveAndFlush(any(Payment.class))).thenAnswer(arg -> arg.getArgument(0));
        
        PaymentResponse response = this.service.charge(1L, new BigDecimal("10000.01"));

        assertEquals(1L, response.orderId());
        assertEquals(PaymentStatus.DECLINED, response.status());
        verify(this.repository).saveAndFlush(any(Payment.class));
    }

    @Test
    public void newOrder_chargeTwice(){
        Payment existing = new Payment();
        existing.setAmount(new BigDecimal(499.00));
        existing.setOrderId(1L);
        existing.setStatus(PaymentStatus.COMPLETED);
        when(this.repository.findByOrderId(1L)).thenReturn(Optional.of(existing));
        
        PaymentResponse response = this.service.charge(1L, new BigDecimal("498.0"));
        
        assertEquals(1L, response.orderId());
        assertEquals(PaymentStatus.COMPLETED, response.status());
        verify(this.repository,never()).saveAndFlush(any(Payment.class));
    }

    @Test
    public void existingOrder_ErrorWhenAmountChanged(){
        Payment existing = new Payment();
        existing.setAmount(new BigDecimal(499.00));
        existing.setOrderId(1L);
        existing.setStatus(PaymentStatus.COMPLETED);
        when(this.repository.findByOrderId(1L)).thenReturn(Optional.of(existing));
        
        assertThrows(PaymentAmountMismatchException.class, () -> this.service.charge(1L,new BigDecimal("498.00")));
        verify(this.repository,never()).saveAndFlush(any(Payment.class));
    }

    

    
}

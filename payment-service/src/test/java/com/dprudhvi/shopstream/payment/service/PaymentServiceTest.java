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
import com.dprudhvi.shopstream.payment.exception.PaymentNotFoundException;
import com.dprudhvi.shopstream.payment.exception.PaymentNotRefundableException;
import com.dprudhvi.shopstream.payment.repository.PaymentRepository;

@ExtendWith(MockitoExtension.class)
public class PaymentServiceTest {
    @Mock
    private PaymentRepository repository;

    @InjectMocks
    private PaymentService service;

    /*-------POST--------*/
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
    public void newOrder_Accepted_when_amount_is_10000(){
        when(this.repository.findByOrderId(1L)).thenReturn(Optional.empty());
        when(this.repository.saveAndFlush(any(Payment.class))).thenAnswer(arg -> arg.getArgument(0));
        
        PaymentResponse response = this.service.charge(1L, new BigDecimal("10000.00"));

        assertEquals(1L, response.orderId());
        assertEquals(PaymentStatus.COMPLETED, response.status());
    
    }

    @Test
    public void existingOrder_returnsOriginal_whenChargedAgain(){
        Payment existing = new Payment();
        existing.setAmount(new BigDecimal("499.00"));
        existing.setOrderId(1L);
        existing.setStatus(PaymentStatus.COMPLETED);
        when(this.repository.findByOrderId(1L)).thenReturn(Optional.of(existing));
        
        PaymentResponse response = this.service.charge(1L, new BigDecimal("499.0"));
        
        assertEquals(1L, response.orderId());
        assertEquals(PaymentStatus.COMPLETED, response.status());
        verify(this.repository,never()).saveAndFlush(any(Payment.class));
    }

    @Test
    public void existingOrder_ErrorWhenAmountChanged(){
        Payment existing = new Payment();
        existing.setAmount(new BigDecimal("499.00"));
        existing.setOrderId(1L);
        existing.setStatus(PaymentStatus.COMPLETED);
        when(this.repository.findByOrderId(1L)).thenReturn(Optional.of(existing));
        
        assertThrows(PaymentAmountMismatchException.class, () -> this.service.charge(1L,new BigDecimal("498.00")));
        verify(this.repository,never()).saveAndFlush(any(Payment.class));
    }  
    /*-------GET--------*/
    @Test
    public void getByOrderId_success(){
        Payment existing = new Payment();
        existing.setAmount(new BigDecimal("499.00"));
        existing.setOrderId(1L);
        existing.setStatus(PaymentStatus.COMPLETED);
        when(this.repository.findByOrderId(1L)).thenReturn(Optional.of(existing));
        
        PaymentResponse response = this.service.getByOrderId(1L);

        assertEquals(1L, response.orderId());
        assertEquals(new BigDecimal("499.00"), response.amount());
        verify(this.repository).findByOrderId(1L);
    }

    @Test
    public void getByOrderId_throwsNotFound_whenNoPaymentExists(){
        when(this.repository.findByOrderId(2L)).thenReturn(Optional.empty());
        assertThrows(PaymentNotFoundException.class, () -> this.service.getByOrderId(2L));
    }
    /*-------REFUND--------*/

    @Test
    public void returnRefunded_whenComplete(){
        Payment existing = new Payment();
        existing.setAmount(new BigDecimal("499.00"));
        existing.setOrderId(1L);
        existing.setStatus(PaymentStatus.COMPLETED);
        when(this.repository.findByOrderId(1L)).thenReturn(Optional.of(existing));
        when(this.repository.saveAndFlush(any(Payment.class))).thenAnswer(arg -> arg.getArgument(0));

        PaymentResponse response = this.service.refund(1L);

        assertEquals(PaymentStatus.REFUNDED, response.status());
    }

    @Test
    public void returnRefunded_whenAlreadyRefund(){
        Payment existing = new Payment();
        existing.setAmount(new BigDecimal("499.00"));
        existing.setOrderId(1L);
        existing.setStatus(PaymentStatus.REFUNDED);
        when(this.repository.findByOrderId(1L)).thenReturn(Optional.of(existing));
        
        PaymentResponse response = this.service.refund(1L);

        assertEquals(PaymentStatus.REFUNDED, response.status());
        verify(this.repository, never()).saveAndFlush(any(Payment.class));
    }

    @Test
    public void returnError_WhenOrderIsAlreadyDeclined(){
        Payment existing = new Payment();
        existing.setAmount(new BigDecimal("499.00"));
        existing.setOrderId(1L);
        existing.setStatus(PaymentStatus.DECLINED);
        when(this.repository.findByOrderId(1L)).thenReturn(Optional.of(existing));
        assertThrows(PaymentNotRefundableException.class, () -> this.service.refund(1L));
        verify(this.repository, never()).saveAndFlush(any(Payment.class));
    }

    @Test
    public void refund_throwsNotFound_whenNoPaymentExists(){
        when(this.repository.findByOrderId(1L)).thenReturn(Optional.empty());
        assertThrows(PaymentNotFoundException.class, () -> this.service.refund(1L));
        
    }
}

package com.dprudhvi.shopstream.payment.service;

import java.math.BigDecimal;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dprudhvi.shopstream.payment.dto.PaymentResponse;
import com.dprudhvi.shopstream.payment.entity.Payment;
import com.dprudhvi.shopstream.payment.entity.PaymentStatus;
import com.dprudhvi.shopstream.payment.exception.PaymentAmountMismatchException;
import com.dprudhvi.shopstream.payment.exception.PaymentNotFoundException;
import com.dprudhvi.shopstream.payment.exception.PaymentNotRefundableException;
import com.dprudhvi.shopstream.payment.repository.PaymentRepository;


@Service
public class PaymentService {

    private final PaymentRepository repository;
    private static final BigDecimal LIMIT = new BigDecimal("10000.00");
    public PaymentService(PaymentRepository repository){
        this.repository = repository;
    }

    @Transactional
    public PaymentResponse charge(Long orderId, BigDecimal amount){
        Optional<Payment> existing = this.repository.findByOrderId(orderId);
        if(existing.isPresent()){
            BigDecimal existingAmount = existing.get().getAmount();
            if(existingAmount.compareTo(amount)!=0){
                throw new PaymentAmountMismatchException(orderId);
            }
            return toResponse(existing.get());
        }
        Payment payment = new Payment();
        payment.setOrderId(orderId);
        payment.setAmount(amount);

        if(amount.compareTo(LIMIT)>0){
            payment.setStatus(PaymentStatus.DECLINED);
        }else{
            payment.setStatus(PaymentStatus.COMPLETED);
        }
        return toResponse(this.repository.saveAndFlush(payment));
    }

    @Transactional(readOnly = true)
    public PaymentResponse getByOrderId(Long orderId){
        Payment payment = this.repository.findByOrderId(orderId).orElseThrow(() -> new PaymentNotFoundException(orderId));
        return toResponse(payment);
    }
    @Transactional
    public PaymentResponse refund(Long orderId){
        Payment payment = this.repository.findByOrderId(orderId).orElseThrow(() -> new PaymentNotFoundException(orderId));
        if(payment.getStatus() == PaymentStatus.REFUNDED){
            return toResponse(payment);
        }else if(payment.getStatus() == PaymentStatus.DECLINED){
            throw new PaymentNotRefundableException(orderId);
        }else{
            payment.setStatus(PaymentStatus.REFUNDED);
        }
        return toResponse(this.repository.saveAndFlush(payment));
    }

    private PaymentResponse toResponse(Payment payment){
        PaymentResponse response = new PaymentResponse(payment.getId(), payment.getOrderId(), payment.getAmount(), payment.getStatus(), payment.getCreatedAt());
        return response;
    }
    
}

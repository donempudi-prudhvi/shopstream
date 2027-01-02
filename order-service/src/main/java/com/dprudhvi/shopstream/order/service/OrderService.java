package com.dprudhvi.shopstream.order.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dprudhvi.shopstream.order.client.CatalogClient;
import com.dprudhvi.shopstream.order.client.InventoryClient;
import com.dprudhvi.shopstream.order.client.PaymentGateway;
import com.dprudhvi.shopstream.order.client.dto.PaymentRequest;
import com.dprudhvi.shopstream.order.client.dto.PaymentResponse;
import com.dprudhvi.shopstream.order.client.dto.ProductResponse;
import com.dprudhvi.shopstream.order.client.dto.ReservationRequest;
import com.dprudhvi.shopstream.order.client.entity.PaymentStatus;
import com.dprudhvi.shopstream.order.dto.OrderItemRequest;
import com.dprudhvi.shopstream.order.dto.OrderItemResponse;
import com.dprudhvi.shopstream.order.dto.OrderRequest;
import com.dprudhvi.shopstream.order.dto.OrderResponse;
import com.dprudhvi.shopstream.order.entity.Order;
import com.dprudhvi.shopstream.order.entity.OrderItem;
import com.dprudhvi.shopstream.order.entity.OrderStatus;
import com.dprudhvi.shopstream.order.exception.OrderNotFoundException;
import com.dprudhvi.shopstream.order.exception.PaymentNotFoundException;
import com.dprudhvi.shopstream.order.exception.PaymentRejectedException;
import com.dprudhvi.shopstream.order.exception.RemoteServiceException;
import com.dprudhvi.shopstream.order.exception.StockUnavailableException;
import com.dprudhvi.shopstream.order.repository.OrderRepository;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;


@Service
public class OrderService{
    private final CatalogClient catalogClient;
    private final OrderRepository orderRepository;
    private final InventoryClient inventoryClient;
    private final OrderFinisher orderFinisher;
    private final PaymentGateway paymentGateway;

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    public  OrderService(CatalogClient catalogClient, OrderRepository repository, InventoryClient inventoryClient, PaymentGateway paymentGateway, OrderFinisher orderFinisher){
        this.catalogClient = catalogClient;
        this.orderRepository = repository;
        this.inventoryClient = inventoryClient;
        this.paymentGateway = paymentGateway;
        this.orderFinisher = orderFinisher;
    }

    public  OrderResponse placeOrder(OrderRequest request, String email, String token){
        Order order = new Order();
        BigDecimal total = BigDecimal.ZERO;
        for(OrderItemRequest item : request.items()){
            ProductResponse product = catalogClient.getProduct(item.productId());
            
            OrderItem orderItem = new OrderItem();
            orderItem.setProductId(product.id());
            orderItem.setQuantity(item.quantity());
            orderItem.setUnitPrice(product.price());
            order.addItem(orderItem);

            total = total.add(product.price().multiply(BigDecimal.valueOf(item.quantity())));
        }
        order.setCustomerEmail(email);
        order.setStatus(OrderStatus.PENDING);
        order.setTotalAmount(total);
        order = orderRepository.save(order);

        List<OrderItem> attempted = new ArrayList<>();
            try{
                for(OrderItem item : order.getItems()){
                    attempted.add(item);
                    inventoryClient.reserveStock(toReservationRequest(order, item), token);
                }
            }catch(StockUnavailableException | RemoteServiceException ex){
                releaseAll(order.getId(), attempted, token);
                order.setStatus(OrderStatus.CANCELLED);
                order = orderFinisher.finish(order);
                log.warn("Cancelling order {}: could not reserve stock", order.getId(), ex);
                return toResponse(order);
            }
        
            try{
                PaymentRequest paymentRequest = new PaymentRequest(order.getId(), order.getTotalAmount());
                PaymentResponse payment = paymentGateway.charge(paymentRequest, token);

                if(payment.status() == PaymentStatus.COMPLETED){
                    order.setStatus(OrderStatus.CONFIRMED);
                }else{
                    releaseAll(order.getId(), attempted, token);
                    order.setStatus(OrderStatus.CANCELLED);
                }
            }catch(CallNotPermittedException ex){
                log.warn("Payment circuit is open, cancelling order {}", order.getId());
                releaseAll(order.getId(), attempted, token);
                order.setStatus(OrderStatus.CANCELLED);
            }catch(PaymentRejectedException | RemoteServiceException ex){
                log.error("Payment result unknown for order {}, leaving it PENDING", order.getId(), ex);
            }
            order = orderFinisher.finish(order);
            return toResponse(order);

    }

    @Transactional(readOnly = true)
    public OrderResponse getById(Long id, String email){
        Order order = orderRepository.findByIdAndCustomerEmail(id, email)
        .orElseThrow(() -> new OrderNotFoundException(id));
        return toResponse(order);
    }

    public OrderResponse settle(Long orderId, String email, String token){
        Order order = orderRepository.findByIdAndCustomerEmail(orderId, email)
        .orElseThrow(() -> new OrderNotFoundException(orderId));
        
        Instant cutoff = Instant.now().minus(Duration.ofMinutes(5));
        if(order.getStatus() != OrderStatus.PENDING || order.getCreatedAt().isAfter(cutoff)){
            return toResponse(order);
        }

        try{
            PaymentResponse payment = paymentGateway.find(orderId, token);

            if(payment.status() == PaymentStatus.COMPLETED){
                order.setStatus(OrderStatus.CONFIRMED);
            }else{
                releaseAll(order.getId(), order.getItems(), token);
                order.setStatus(OrderStatus.CANCELLED);
            }
        }catch(PaymentNotFoundException ex){
            releaseAll(order.getId(), order.getItems(), token);
            order.setStatus(OrderStatus.CANCELLED);
        }catch(CallNotPermittedException | RemoteServiceException ex){
                log.error("Payment result unknown for order {}, leaving it PENDING", order.getId(), ex);
                return toResponse(order);
        }
        order = orderFinisher.finish(order);
        return toResponse(order);
    }
    
    /* Helper methods */

    private void releaseAll(Long orderId, List<OrderItem> items, String token){
    for(OrderItem item : items){
        try{
            inventoryClient.releaseStock(orderId, item.getProductId(), token);
        }catch(RemoteServiceException ex){
            log.error("Could not release stock for order {} product {}", orderId, item.getProductId(), ex);
        }
    }
    }

    private ReservationRequest toReservationRequest(Order order, OrderItem item){
        return new ReservationRequest(order.getId(), item.getProductId(), item.getQuantity());
    }


    private OrderResponse toResponse(Order order){
        List<OrderItemResponse> orderItemResponses = order.getItems().stream()
                                                    .map(item -> new OrderItemResponse(item.getProductId(), item.getQuantity(), item.getUnitPrice()))
                                                    .toList();
        return new OrderResponse(order.getId(), order.getStatus(), order.getTotalAmount(), orderItemResponses , order.getCreatedAt());
    }
    
}

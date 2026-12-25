package com.dprudhvi.shopstream.order.service;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.stereotype.Service;

import com.dprudhvi.shopstream.order.client.CatalogClient;
import com.dprudhvi.shopstream.order.client.dto.ProductResponse;
import com.dprudhvi.shopstream.order.dto.OrderItemRequest;
import com.dprudhvi.shopstream.order.dto.OrderItemResponse;
import com.dprudhvi.shopstream.order.dto.OrderRequest;
import com.dprudhvi.shopstream.order.dto.OrderResponse;
import com.dprudhvi.shopstream.order.entity.Order;
import com.dprudhvi.shopstream.order.entity.OrderItem;
import com.dprudhvi.shopstream.order.entity.OrderStatus;
import com.dprudhvi.shopstream.order.repository.OrderRepository;

@Service
public class OrderService{
    private final CatalogClient catalogClient;
    private final OrderRepository orderRepository;
    
    public  OrderService(CatalogClient catalogClient, OrderRepository repository){
        this.catalogClient = catalogClient;
        this.orderRepository = repository;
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
        return  toResponse(order);

    }
    private OrderResponse toResponse(Order order){
        List<OrderItemResponse> orderItemResponses = order.getItems().stream()
                                                    .map(item -> new OrderItemResponse(item.getProductId(), item.getQuantity(), item.getUnitPrice()))
                                                    .toList();
        return new OrderResponse(order.getId(), order.getStatus(), order.getTotalAmount(), orderItemResponses , order.getCreatedAt());
    }
    
}

package com.dprudhvi.shopstream.order.service;

import com.dprudhvi.shopstream.order.repository.OutboxRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.dprudhvi.shopstream.order.dto.OrderEvent;
import com.dprudhvi.shopstream.order.entity.Order;
import com.dprudhvi.shopstream.order.entity.OrderStatus;
import com.dprudhvi.shopstream.order.entity.OutboxMessage;
import com.dprudhvi.shopstream.order.repository.OrderRepository;

import tools.jackson.databind.json.JsonMapper;

@Component
public class OrderFinisher {

    private final OutboxRepository outboxRepository;
    private final OrderRepository orderRepository;
    private final JsonMapper jsonMapper;

    public OrderFinisher(OrderRepository orderRepository, OutboxRepository outboxRepository, JsonMapper jsonMapper ){
        this.orderRepository = orderRepository;
        this.outboxRepository = outboxRepository;
        this.jsonMapper = jsonMapper;
    }
    @Transactional
    public Order finish(Order order){
        Order saved = orderRepository.save(order);
        
        if(saved.getStatus() != OrderStatus.PENDING){
            OrderEvent orderEvent = new OrderEvent(saved.getId(),saved.getCustomerEmail() , saved.getStatus(), saved.getTotalAmount());
            OutboxMessage message = new OutboxMessage();
            message.setOrderId(saved.getId());
            message.setPayload(jsonMapper.writeValueAsString(orderEvent));
            outboxRepository.save(message);
        }
        return saved;
    }
    
}

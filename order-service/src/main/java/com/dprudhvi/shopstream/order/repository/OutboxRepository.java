package com.dprudhvi.shopstream.order.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.dprudhvi.shopstream.order.entity.OutboxMessage;

public interface OutboxRepository extends JpaRepository<OutboxMessage, Long>{

    
} 
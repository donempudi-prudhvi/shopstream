package com.dprudhvi.shopstream.order.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.dprudhvi.shopstream.order.entity.Order;

public interface OrderRepository extends JpaRepository<Order, Long> {
}

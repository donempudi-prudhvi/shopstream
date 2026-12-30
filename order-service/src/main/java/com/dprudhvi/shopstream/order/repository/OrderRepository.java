package com.dprudhvi.shopstream.order.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import com.dprudhvi.shopstream.order.entity.Order;

public interface OrderRepository extends JpaRepository<Order, Long> {
    @EntityGraph(attributePaths = "items")
    Optional<Order> findByIdAndCustomerEmail(Long id, String customerEmail);
}

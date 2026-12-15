package com.dprudhvi.shopstream.inventory.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.dprudhvi.shopstream.inventory.entity.Reservation;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {
    Optional<Reservation> findByOrderIdAndProductId(Long orderId, Long productId);
}

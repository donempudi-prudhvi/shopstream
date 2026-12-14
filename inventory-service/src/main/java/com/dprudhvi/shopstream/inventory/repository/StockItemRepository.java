package com.dprudhvi.shopstream.inventory.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.dprudhvi.shopstream.inventory.entity.StockItem;

public interface StockItemRepository extends JpaRepository<StockItem, Integer>{
    
}

package com.dprudhvi.shopstream.inventory;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.resilience.annotation.EnableResilientMethods;

@SpringBootApplication
@EnableResilientMethods
public class InventoryServiceApplication{
    public static void main(String[] args){
        SpringApplication.run(InventoryServiceApplication.class, args);
    }
}

package com.dprudhvi.shopstream.user.entity;


import java.time.Instant;

import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity 
@Table(name="users") 
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)  
    private Long id;
    private String email;

    @Column(name = "password_hash")
    private String passwordHash;

    private String role;

   @Column(name = "created_at", insertable = false, updatable = false)
   @Generated(event = EventType.INSERT)
    private Instant createdAt;

   public User() {
   }

   public Long getId() {
    return id;
   }

   public void setId(Long id) {
    this.id = id;
   }

   public String getEmail() {
    return email;
   }

   public void setEmail(String email) {
    this.email = email;
   }

   public String getPasswordHash() {
    return passwordHash;
   }

   public void setPasswordHash(String passwordHash) {
    this.passwordHash = passwordHash;
   }

   public String getRole() {
    return role;
   }

   public void setRole(String role) {
    this.role = role;
   }

   public Instant getCreatedAt() {
    return createdAt;
   }

   public void setCreatedAt(Instant createdAt) {
    this.createdAt = createdAt;
   }    
}

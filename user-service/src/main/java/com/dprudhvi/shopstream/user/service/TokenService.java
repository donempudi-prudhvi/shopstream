package com.dprudhvi.shopstream.user.service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import com.dprudhvi.shopstream.user.entity.User;


@Service 
public class TokenService {
    private final JwtEncoder jwtEncoder;
    private final long expiryMinutes;
    
    public TokenService(JwtEncoder jwtEncoder, @Value("${app.jwt.expiry-minutes}") long expiryMinutes){
        this.jwtEncoder = jwtEncoder;
        this.expiryMinutes = expiryMinutes;
    }
    public String generateToken(User user){
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                                .issuer("shopstream-user-service")
                                .issuedAt(now)
                                .expiresAt(now.plus(this.expiryMinutes, ChronoUnit.MINUTES))
                                .subject(user.getEmail())
                                .claim("roles", List.of(user.getRole())).build();

        return this.jwtEncoder
                    .encode(JwtEncoderParameters
                            .from(JwsHeader.with(MacAlgorithm.HS256).build(),claims))
                            .getTokenValue();
    }

    public long expirySeconds() {
    return expiryMinutes * 60;
    }
}

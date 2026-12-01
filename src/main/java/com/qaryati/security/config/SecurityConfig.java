
package com.qaryati.security.config;

import org.springframework.context.annotation.Bean;
import tools.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import com.qaryati.security.ratelimit.LoginRateLimitFilter;
import com.qaryati.security.ratelimit.LoginRateLimitService;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationConverter jwtAuthenticationConverter,
            LoginRateLimitService loginRateLimitService, ObjectMapper json)
            throws Exception {

        http
                .addFilterBefore(new SecurityErrorBodyFilter(json), BearerTokenAuthenticationFilter.class)
                .addFilterBefore(new LoginRateLimitFilter(loginRateLimitService, json), BearerTokenAuthenticationFilter.class)
                // For stateless REST APIs using Bearer JWT,
                // without cookie-based authentication
                .csrf(csrf -> csrf.disable())

                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )

                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/v1/auth/login"
                        ).permitAll()
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/v1/public/villages",
                                "/api/v1/public/villages/{id}",
                                "/api/v1/public/villages/{villageId}/population-records",
                                "/api/v1/public/villages/{villageId}/historical-overview",
                                "/api/v1/public/villages/{villageId}/historical-events",
                                "/api/v1/public/villages/{villageId}/heritage-sites",
                                "/api/v1/public/villages/{villageId}/cultural-heritage",
                                "/api/v1/public/governorates",
                                "/api/v1/public/local-authorities"
                        ).permitAll()
                        .anyRequest().authenticated()
                )

                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt
                                .jwtAuthenticationConverter(
                                        jwtAuthenticationConverter
                                )
                        )
                );

        return http.build();
    }

    @Bean
    public AuthenticationManager authenticationManager(
            AuthenticationConfiguration configuration)
            throws Exception {

        return configuration.getAuthenticationManager();
    }
}

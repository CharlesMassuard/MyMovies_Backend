package fr.charlesmassuard.mymovies_api.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.*;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import jakarta.servlet.http.HttpServletResponse; // Nouvel import
import fr.charlesmassuard.mymovies_api.service.I18nService;

import java.util.List;

@Configuration
public class SecurityConfig {

    private final JwtFilter jwtFilter;
    private final I18nService i18n;

    public SecurityConfig(JwtFilter jwtFilter, I18nService i18n) {
        this.jwtFilter = jwtFilter;
        this.i18n = i18n;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http){
        http
            .csrf(csrf -> csrf.disable())
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS)) 
            
            // AJOUT: Force Spring à renvoyer 401 (Unauthorized) au lieu de 403 (Forbidden)
            .exceptionHandling(exc -> exc
                .authenticationEntryPoint((request, response, authException) -> {
                    response.sendError(HttpServletResponse.SC_UNAUTHORIZED, i18n.get("error.unauthorized"));
                })
            )
            
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/movies/**").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/series/**").permitAll() 
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/person/**").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/public/**").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/auth/check-username").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/auth/login").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/auth/register").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/auth/refresh").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/auth/reset-password").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/auth/forgot-password").permitAll()
                .anyRequest().authenticated()
            )
            .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.of("http://localhost:5173", "http://localhost:5174", "https://mymovies.charlesmassuard.com"));
        config.setAllowedMethods(List.of("GET","POST","PUT","DELETE","OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}

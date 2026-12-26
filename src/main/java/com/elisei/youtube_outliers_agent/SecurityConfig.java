package com.elisei.youtube_outliers_agent;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.RequestMatcher;

@Configuration
@org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    private final UsuarioDetailsService usuarioDetailsService;

    public SecurityConfig(UsuarioDetailsService usuarioDetailsService) {
        this.usuarioDetailsService = usuarioDetailsService;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                // CSRF activado en modo "SPA": el token viaja en la cookie XSRF-TOKEN y las páginas
                // lo devuelven en la cabecera X-XSRF-TOKEN en cada petición que modifica algo.
                // Los formularios Thymeleaf con th:action lo incluyen solos.
                .csrf(csrf -> csrf.spa())
                .authorizeHttpRequests(auth -> auth
                        // Públicas: login, registro, estilos e imágenes
                        .requestMatchers(
                                "/login",
                                "/registro",
                                "/api/auth/registro",
                                "/images/**",
                                "/css/**",
                                "/legal/**",
                                "/favicon.ico"
                        ).permitAll()
                        // Todo lo demás pide sesión iniciada
                        .anyRequest().authenticated()
                )
                .formLogin(form -> form
                        .loginPage("/login")
                        .loginProcessingUrl("/login")
                        .usernameParameter("email")
                        .passwordParameter("password")
                        .defaultSuccessUrl("/", true)
                        .failureUrl("/login?error")
                        .permitAll()
                )
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessUrl("/login?logout")
                        .permitAll()
                )
                .rememberMe(rm -> rm
                        // Cookie "remember-me" que dura 30 días. Sobrevive al reinicio del servidor,
                        // así que el usuario sigue dentro sin tener que volver a iniciar sesión.
                        .key("outlierfinder-remember-me-key")
                        .tokenValiditySeconds(60 * 60 * 24 * 30)
                        .userDetailsService(usuarioDetailsService)
                        .alwaysRemember(true)
                )
                .exceptionHandling(ex -> ex
                        // Para peticiones a /api/** devolvemos 401 (JSON-amigable).
                        // Para el resto, redirige a /login como antes.
                        .defaultAuthenticationEntryPointFor(
                                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                                (RequestMatcher) req -> req.getRequestURI() != null && req.getRequestURI().startsWith("/api/")
                        )
                        .defaultAuthenticationEntryPointFor(
                                new LoginUrlAuthenticationEntryPoint("/login"),
                                (RequestMatcher) req -> true
                        )
                );
        return http.build();
    }
}

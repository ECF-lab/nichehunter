package com.elisei.youtube_outliers_agent;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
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
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.util.UUID;

@Configuration
@org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    private final UsuarioDetailsService usuarioDetailsService;

    /** Clave que firma la cookie de "recordarme". Viene de la variable REMEMBERME_KEY. */
    private final String claveRecordarme;

    public SecurityConfig(UsuarioDetailsService usuarioDetailsService,
                          @Value("${rememberme.key:}") String clave) {
        this.usuarioDetailsService = usuarioDetailsService;
        if (clave.isBlank()) {
            // Sin variable se usa una al azar: funciona igual, pero al reiniciar hay que volver a entrar.
            LoggerFactory.getLogger(SecurityConfig.class)
                    .warn("REMEMBERME_KEY no está definida: las sesiones recordadas se perderán al reiniciar");
            clave = UUID.randomUUID().toString();
        }
        this.claveRecordarme = clave;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        LimiteIntentosFilter limite = new LimiteIntentosFilter();
        http
                .addFilterBefore(limite, UsernamePasswordAuthenticationFilter.class)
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
                        .successHandler((request, response, authentication) -> {
                            limite.loginCorrecto(request);
                            response.sendRedirect(request.getContextPath() + "/");
                        })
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
                        .key(claveRecordarme)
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

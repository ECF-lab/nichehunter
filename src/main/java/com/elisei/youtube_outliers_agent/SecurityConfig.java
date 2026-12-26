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

import org.springframework.core.io.ClassPathResource;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

import org.springframework.security.web.savedrequest.NullRequestCache;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    private final UsuarioRepository usuarioRepository;

    public SecurityConfig(UsuarioDetailsService usuarioDetailsService,
                          UsuarioRepository usuarioRepository,
                          @Value("${rememberme.key:}") String clave) {
        this.usuarioDetailsService = usuarioDetailsService;
        this.usuarioRepository = usuarioRepository;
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
        SesionValidaFilter sesionValida = new SesionValidaFilter(usuarioRepository);
        String csp = politicaContenido();
        http
                .addFilterBefore(limite, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(sesionValida, AuthorizationFilter.class)
                // Sin caché de peticiones: un visitante anónimo no crea sesiones en el servidor.
                .requestCache(c -> c.requestCache(new NullRequestCache()))
                .headers(headers -> headers
                        .contentSecurityPolicy(c -> c.policyDirectives(csp))
                        .referrerPolicy(r -> r.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        .permissionsPolicyHeader(p -> p.policy("camera=(), microphone=(), geolocation=(), payment=()")))
                // CSRF activado en modo "SPA": el token viaja en la cookie XSRF-TOKEN y las páginas
                // lo devuelven en la cabecera X-XSRF-TOKEN en cada petición que modifica algo.
                // Los formularios Thymeleaf con th:action lo incluyen solos.
                .csrf(csrf -> csrf.spa())
                .authorizeHttpRequests(auth -> auth
                        // Públicas: login, registro, estilos e imágenes
                        .requestMatchers(
                                "/login",
                                "/registro",
                                "/olvide",
                                "/restablecer",
                                "/confirmar",
                                "/reenviar",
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
                            sesionValida.marcar(request, authentication.getName());
                            response.sendRedirect(request.getContextPath() + "/");
                        })
                        .failureHandler((request, response, exception) -> {
                            // Sin el email: basta con saber que ha habido un fallo y desde dónde.
                            LoggerFactory.getLogger(SecurityConfig.class)
                                    .warn("Inicio de sesión fallido desde {}", LimiteIntentosFilter.ip(request));
                            response.sendRedirect(request.getContextPath() + "/login?error");
                        })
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

    /**
     * Solo se ejecutan los scripts que ya vienen en las páginas (identificados por su huella):
     * un script colado desde fuera no arranca. Los estilos en línea sí se permiten.
     */
    private static String politicaContenido() {
        StringBuilder scripts = new StringBuilder("'self'");
        for (String pagina : new String[]{"static/index.html", "templates/admin-codigos.html"}) {
            try (InputStream in = new ClassPathResource(pagina).getInputStream()) {
                // El navegador calcula la huella con saltos de línea LF.
                String html = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
                Matcher m = Pattern.compile("<script>(.*?)</script>", Pattern.DOTALL).matcher(html);
                while (m.find()) {
                    byte[] huella = MessageDigest.getInstance("SHA-256")
                            .digest(m.group(1).getBytes(StandardCharsets.UTF_8));
                    scripts.append(" 'sha256-").append(Base64.getEncoder().encodeToString(huella)).append("'");
                }
            } catch (IOException | NoSuchAlgorithmException e) {
                throw new IllegalStateException("No se pudo preparar la política de contenido de " + pagina, e);
            }
        }
        return "default-src 'self'; script-src " + scripts + "; style-src 'self' 'unsafe-inline'; "
                + "img-src 'self' data: https://i.ytimg.com https://img.youtube.com https://yt3.ggpht.com; "
                + "connect-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'";
    }
}

package com.elisei.youtube_outliers_agent;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Al arrancar la aplicación, si hay una propiedad admin.email configurada,
 * busca ese usuario y lo marca como ADMIN. Así Elisei no tiene que tocar pgAdmin.
 *
 * Configuración en application.properties:
 *   admin.email=tu@email.com
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    @Value("${admin.email:}")
    private String adminEmail;

    private final UsuarioRepository usuarioRepository;

    public AdminBootstrap(UsuarioRepository usuarioRepository) {
        this.usuarioRepository = usuarioRepository;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (adminEmail == null || adminEmail.isBlank()) return;
        String email = adminEmail.trim().toLowerCase();
        usuarioRepository.findByEmail(email).ifPresent(u -> {
            if (!"ADMIN".equalsIgnoreCase(u.getRol())) {
                u.setRol("ADMIN");
                usuarioRepository.save(u);
                org.slf4j.LoggerFactory.getLogger(AdminBootstrap.class)
                        .info("Usuario {} marcado como ADMIN automáticamente", u.getId());
            }
        });
    }
}

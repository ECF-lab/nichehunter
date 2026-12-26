package com.elisei.youtube_outliers_agent;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Enlaces para poner una contraseña nueva. No se guardan en la base de datos: van firmados.
 * La firma incluye la huella de la contraseña actual, así que cada enlace sirve una sola vez.
 */
@Component
class EnlaceRecuperacion {

    static final long MINUTOS = 30;

    private final byte[] clave;
    private final UsuarioRepository usuarioRepository;

    EnlaceRecuperacion(@Value("${rememberme.key:}") String secreto, UsuarioRepository usuarioRepository) {
        this.usuarioRepository = usuarioRepository;
        if (secreto.isBlank()) {
            byte[] azar = new byte[32];
            new SecureRandom().nextBytes(azar);
            this.clave = azar;
        } else {
            this.clave = secreto.getBytes(StandardCharsets.UTF_8);
        }
    }

    String crear(Usuario u) {
        long caduca = System.currentTimeMillis() + MINUTOS * 60_000;
        return u.getId() + "." + caduca + "." + firmar(u.getId(), caduca, u.getPasswordHash());
    }

    /** El usuario del enlace, o vacío si está caducado, tocado o ya usado. */
    Optional<Usuario> comprobar(String token) {
        if (token == null || token.length() > 200) return Optional.empty();
        String[] partes = token.split("\\.");
        if (partes.length != 3) return Optional.empty();
        try {
            long id = Long.parseLong(partes[0]);
            long caduca = Long.parseLong(partes[1]);
            if (caduca < System.currentTimeMillis()) return Optional.empty();
            return usuarioRepository.findById(id).filter(u -> MessageDigest.isEqual(
                    firmar(id, caduca, u.getPasswordHash()).getBytes(StandardCharsets.UTF_8),
                    partes[2].getBytes(StandardCharsets.UTF_8)));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private String firmar(long id, long caduca, String huella) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(clave, "HmacSHA256"));
            byte[] firma = mac.doFinal(("recuperar|" + id + "|" + caduca + "|" + huella)
                    .getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(firma);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo firmar el enlace", e);
        }
    }
}

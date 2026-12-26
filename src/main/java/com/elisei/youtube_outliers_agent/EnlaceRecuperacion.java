package com.elisei.youtube_outliers_agent;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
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
    static final long HORAS_CONFIRMAR = 24;

    private final byte[] clave;
    private final SecureRandom azar = new SecureRandom();
    private final UsuarioRepository usuarioRepository;

    EnlaceRecuperacion(@Value("${rememberme.key:}") String secreto, UsuarioRepository usuarioRepository) {
        this.usuarioRepository = usuarioRepository;
        if (secreto.isBlank()) {
            byte[] nueva = new byte[32];
            azar.nextBytes(nueva);
            this.clave = nueva;
        } else {
            this.clave = secreto.getBytes(StandardCharsets.UTF_8);
        }
    }

    String crear(Usuario u) {
        return crear("recuperar", u, System.currentTimeMillis() + MINUTOS * 60_000);
    }

    /** Enlace de confirmar correo. Lleva otra firma: no vale para cambiar la contraseña, ni al revés. */
    String crearConfirmacion(Usuario u) {
        return crearConfirmacion(u, System.currentTimeMillis() + HORAS_CONFIRMAR * 60 * 60_000);
    }

    String crearConfirmacion(Usuario u, long caduca) {
        return crear("confirmar", u, caduca);
    }

    // El número de usuario y la caducidad van cifrados: en orden, delatarían si un correo ya tenía cuenta.
    private String crear(String uso, Usuario u, long caduca) {
        try {
            byte[] iv = new byte[12];
            azar.nextBytes(iv);
            byte[] cifrado = cifrador(Cipher.ENCRYPT_MODE, uso, iv)
                    .doFinal(ByteBuffer.allocate(16).putLong(u.getId()).putLong(caduca).array());
            byte[] datos = ByteBuffer.allocate(iv.length + cifrado.length).put(iv).put(cifrado).array();
            return Base64.getUrlEncoder().withoutPadding().encodeToString(datos)
                    + "." + firmar(uso, u.getId(), caduca, u.getPasswordHash());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo crear el enlace", e);
        }
    }

    private Cipher cifrador(int modo, String uso, byte[] iv) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(clave, "HmacSHA256"));
        SecretKeySpec llave = new SecretKeySpec(mac.doFinal("cifrado-enlaces".getBytes(StandardCharsets.UTF_8)), "AES");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(modo, llave, new GCMParameterSpec(128, iv));
        cipher.updateAAD(uso.getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    /** El usuario del enlace, o vacío si está caducado, tocado o ya usado. */
    Optional<Usuario> comprobar(String token) {
        return comprobar("recuperar", token).filter(u -> !u.pendiente());
    }

    Optional<Usuario> comprobarConfirmacion(String token) {
        return comprobar("confirmar", token).filter(Usuario::pendiente);
    }

    private Optional<Usuario> comprobar(String uso, String token) {
        if (token == null || token.length() > 200) return Optional.empty();
        String[] partes = token.split("\\.");
        if (partes.length != 2) return Optional.empty();
        try {
            byte[] datos = Base64.getUrlDecoder().decode(partes[0]);
            if (datos.length != 44) return Optional.empty();
            ByteBuffer claro = ByteBuffer.wrap(cifrador(Cipher.DECRYPT_MODE, uso, Arrays.copyOf(datos, 12))
                    .doFinal(datos, 12, datos.length - 12));
            long id = claro.getLong();
            long caduca = claro.getLong();
            if (caduca < System.currentTimeMillis()) return Optional.empty();
            return usuarioRepository.findById(id).filter(u -> MessageDigest.isEqual(
                    firmar(uso, id, caduca, u.getPasswordHash()).getBytes(StandardCharsets.UTF_8),
                    partes[1].getBytes(StandardCharsets.UTF_8)));
        } catch (IllegalArgumentException | GeneralSecurityException e) {
            return Optional.empty();
        }
    }

    private String firmar(String uso, long id, long caduca, String huella) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(clave, "HmacSHA256"));
            byte[] firma = mac.doFinal((uso + "|" + id + "|" + caduca + "|" + huella)
                    .getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(firma);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo firmar el enlace", e);
        }
    }
}

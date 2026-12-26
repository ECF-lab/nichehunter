package com.elisei.youtube_outliers_agent;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pruebas de extremo a extremo con servidores falsos de YouTube e IA.
 * BORRA las tablas: solo se ejecuta contra una base de datos desechable (NICHE_TEST_DB=si).
 */
@EnabledIfEnvironmentVariable(named = "NICHE_TEST_DB", matches = "si")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "youtube.api.key=falsa", "gemini.api.key=falsa", "rememberme.key=clave-de-pruebas",
        "admin.email=jefe@prueba.test", "puntos.diarios=35", "youtube.busquedas.dia=1000",
        "logging.file.name=build/pruebas.log"})
class NicheHunterIT {

    private static final String CLAVE = "clave-de-prueba-1";
    private static final HttpServer FALSO;
    private static final AtomicInteger FALLOS_BUSQUEDA = new AtomicInteger();
    private static final List<String> PETICIONES_IA = new CopyOnWriteArrayList<>();
    private static final AtomicInteger IPS = new AtomicInteger();
    private static final List<String> CORREOS = new CopyOnWriteArrayList<>();

    static {
        try {
            FALSO = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        FALSO.createContext("/", x -> {
            String ruta = x.getRequestURI().getPath();
            int codigo = 200;
            String json;
            if (ruta.endsWith("/search")) {
                if (FALLOS_BUSQUEDA.get() > 0) {
                    codigo = 503;
                    json = "{}";
                } else {
                    json = "{\"items\":[{\"id\":{\"videoId\":\"vid00000001\"},\"snippet\":{\"channelId\":\"c1\","
                            + "\"title\":\"Uno &#39;dos&#39;\",\"channelTitle\":\"Canal\",\"publishedAt\":\"2026-01-01T00:00:00Z\"}}]}";
                }
            } else if (ruta.endsWith("/videos")) {
                json = "{\"items\":[{\"id\":\"vid00000001\",\"statistics\":{\"viewCount\":\"90000\"},"
                        + "\"contentDetails\":{\"duration\":\"PT5M\"},\"snippet\":{\"description\":\"d\"}}]}";
            } else if (ruta.endsWith("/channels")) {
                json = "{\"items\":[{\"id\":\"c1\",\"snippet\":{\"publishedAt\":\"2025-01-01T00:00:00Z\"},"
                        + "\"statistics\":{\"subscriberCount\":\"100\"}}]}";
            } else if (ruta.endsWith("/emails")) {
                CORREOS.add(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                json = "{}";
            } else {
                PETICIONES_IA.add(x.getRequestURI() + " clave-en-cabecera="
                        + x.getRequestHeaders().containsKey("x-goog-api-key"));
                json = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"0|SI|encaja\\nfrase nueva\"}]}}]}";
            }
            x.getRequestBody().readAllBytes();
            byte[] b = json.getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().add("Content-Type", "application/json");
            x.sendResponseHeaders(codigo, b.length);
            x.getResponseBody().write(b);
            x.close();
        });
        FALSO.start();
    }

    @DynamicPropertySource
    static void servidoresFalsos(DynamicPropertyRegistry r) {
        String url = "http://127.0.0.1:" + FALSO.getAddress().getPort();
        r.add("youtube.api.url", () -> url);
        r.add("gemini.api.url", () -> url);
        r.add("openai.api.url", () -> url);
        r.add("resend.api.key", () -> "falsa");
        r.add("resend.api.url", () -> url);
    }

    @AfterAll
    static void parar() {
        FALSO.stop(0);
    }

    @Value("${local.server.port}")
    int puerto;

    @Autowired
    JdbcTemplate bd;

    @Autowired
    RegistroPendiente registros;

    @Autowired
    CorreoService correo;

    @Autowired
    LimpiezaDatosJob limpieza;

    @Autowired
    EnlaceRecuperacion enlaces;

    @Autowired
    UsuarioRepository usuarios;

    @BeforeEach
    void vaciar() {
        bd.execute("truncate table usuarios, codigos_acceso, video_outliers restart identity cascade");
        FALLOS_BUSQUEDA.set(0);
        PETICIONES_IA.clear();
        CORREOS.clear();
        registros.olvidarLimites();
        correo.olvidarLimites();
    }

    private String pedirEnlace(Navegador n, String email) throws InterruptedException {
        int antes = CORREOS.size();
        n.get("/olvide");
        assertEquals("/olvide?enviado", destino(n.post("/olvide", "email", email)));
        for (int i = 0; i < 100 && CORREOS.size() == antes; i++) Thread.sleep(50);
        var m = java.util.regex.Pattern.compile("restablecer\\?token=([A-Za-z0-9._-]+)").matcher(CORREOS.get(antes));
        assertTrue(m.find(), CORREOS.get(antes));
        return m.group(1);
    }

    @Test
    void recuperarContrasenaUnaSolaVezYLevantaElBloqueo() throws InterruptedException {
        Navegador dentro = usuario("r@prueba.test");
        Navegador n = new Navegador();
        for (int i = 0; i < 6; i++) n.entrar("r@prueba.test", "mala-mala-mala");
        assertEquals("/login?bloqueado", n.entrar("r@prueba.test", CLAVE));

        String token = pedirEnlace(n, "R@Prueba.test ");
        assertTrue(n.get("/restablecer?token=" + token).body().contains("name=\"nueva\""));
        assertEquals("200", destino(n.post("/restablecer", "token", token, "nueva", "corta")));
        assertEquals("200", destino(n.post("/restablecer", "token", token + "x", "nueva", "otra-clave-nueva-9")));
        assertEquals("/login?cambiada", destino(n.post("/restablecer", "token", token, "nueva", "otra-clave-nueva-9")));

        assertEquals("/", n.entrar("r@prueba.test", "otra-clave-nueva-9"));
        assertEquals(401, dentro.get("/api/auth/yo").statusCode());
        assertFalse(n.get("/restablecer?token=" + token).body().contains("name=\"nueva\""));
    }

    @Test
    void recuperarNoDelataCuentasNiPermiteBombardear() throws InterruptedException {
        usuario("a@prueba.test");
        Navegador n = new Navegador();
        n.get("/olvide");
        assertEquals("/olvide?enviado", destino(n.post("/olvide", "email", "nadie@prueba.test")));
        // Insistir con el email de otro no lo bloquea, y solo sale un correo cada 20 minutos.
        for (int i = 0; i < 6; i++) {
            Navegador otro = new Navegador();
            otro.get("/olvide");
            assertEquals("/olvide?enviado", destino(otro.post("/olvide", "email", "a@prueba.test")));
        }
        esperarCorreo(1, "restablecer?token=");
        Thread.sleep(300);
        assertEquals(2, CORREOS.size()); // 1 de confirmar la cuenta y 1 de recuperar
    }

    /** Un navegador mínimo: guarda cookies y manda el token CSRF. Cada uno tiene su propia IP. */
    private class Navegador {
        final HttpClient http = HttpClient.newHttpClient();
        final Map<String, String> cookies = new LinkedHashMap<>();
        final String ip = "10.9." + (IPS.incrementAndGet() / 250) + "." + (IPS.get() % 250);
        final Map<String, String> extra = new LinkedHashMap<>();

        HttpRequest peticion(String metodo, String ruta, String cuerpo, String tipo) {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + ruta))
                    .header("X-Real-IP", ip);
            extra.forEach(b::header);
            if (!cookies.isEmpty()) {
                b.header("Cookie", String.join("; ", cookies.entrySet().stream()
                        .map(e -> e.getKey() + "=" + e.getValue()).toList()));
            }
            if (!"GET".equals(metodo)) b.header("X-XSRF-TOKEN", cookies.getOrDefault("XSRF-TOKEN", ""));
            if (cuerpo != null) b.header("Content-Type", tipo);
            return b.method(metodo, cuerpo == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(cuerpo)).build();
        }

        HttpResponse<String> enviar(HttpRequest p) {
            try {
                HttpResponse<String> r = http.send(p, HttpResponse.BodyHandlers.ofString());
                for (String c : r.headers().allValues("set-cookie")) {
                    String[] par = c.split(";", 2)[0].split("=", 2);
                    if (par.length < 2 || par[1].isEmpty()) cookies.remove(par[0]);
                    else cookies.put(par[0], par[1]);
                }
                return r;
            } catch (IOException | InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }

        HttpResponse<String> get(String ruta) {
            return enviar(peticion("GET", ruta, null, null));
        }

        HttpResponse<String> post(String ruta, String... pares) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < pares.length; i += 2) {
                if (i > 0) sb.append('&');
                sb.append(pares[i]).append('=').append(URLEncoder.encode(pares[i + 1], StandardCharsets.UTF_8));
            }
            return enviar(peticion("POST", ruta, sb.toString(), "application/x-www-form-urlencoded"));
        }

        HttpResponse<String> json(String ruta, String cuerpo) {
            return enviar(peticion("POST", ruta, cuerpo, "application/json"));
        }

        HttpResponse<String> registrar(String email, String password, String codigo) {
            get("/login");
            return post("/api/auth/registro", "email", email, "password", password, "codigo", codigo);
        }

        String entrar(String email, String password) {
            get("/login");
            return destino(post("/login", "email", email, "password", password));
        }
    }

    private static String destino(HttpResponse<?> r) {
        return r.headers().firstValue("location").map(l -> l.replaceFirst("^https?://[^/]+", "")).orElse("" + r.statusCode());
    }

    private String esperarCorreo(int desde, String texto) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            for (int k = desde; k < CORREOS.size(); k++) {
                if (CORREOS.get(k).contains(texto)) return CORREOS.get(k);
            }
            Thread.sleep(50);
        }
        throw new AssertionError("No llegó el correo con: " + texto);
    }

    /** El token del último correo de ese tipo enviado a esa dirección. */
    private String token(String email, String tipo, int desde) {
        try {
            esperarCorreo(desde, "\"" + email + "\"");
            var patron = java.util.regex.Pattern.compile(tipo + "\\?token=([A-Za-z0-9._-]+)");
            for (int k = CORREOS.size() - 1; k >= desde; k--) {
                var m = patron.matcher(CORREOS.get(k));
                if (CORREOS.get(k).contains("\"" + email + "\"") && m.find()) return m.group(1);
            }
            throw new AssertionError("Sin enlace para " + email);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private String registrarPendiente(Navegador n, String email, String password, String codigo) {
        int antes = CORREOS.size();
        assertEquals("/registro?enviado", destino(n.registrar(email, password, codigo)));
        return token(email, "confirmar", antes);
    }

    private static HttpResponse<String> confirmarRespuesta(Navegador n, String token, String password) {
        n.get("/reenviar");
        return n.post("/confirmar", "token", token, "password", password);
    }

    private static String confirmar(Navegador n, String token, String password) {
        return destino(confirmarRespuesta(n, token, password));
    }

    private void codigo(String c, int usos) {
        bd.update("insert into codigos_acceso(codigo,duracion_dias,max_usos,usos_actuales,creado_en) values(?,7,?,0,now())", c, usos);
    }

    private Navegador usuario(String email) {
        Navegador n = new Navegador();
        String c = ("C" + n.ip).replace('.', '-');
        codigo(c, 1);
        String token = registrarPendiente(n, email, CLAVE, c);
        assertEquals("/login?confirmada", confirmar(n, token, CLAVE));
        assertEquals("/", n.entrar(email, CLAVE));
        n.get("/");
        return n;
    }

    private int entero(String sql) {
        return bd.queryForObject(sql, Integer.class);
    }

    private static HttpResponse<String> buscar(Navegador n) {
        return n.post("/api/outliers/buscar", "nicho", "prueba {x}");
    }

    @Test
    void entrarBuscarHistorialYSalir() {
        Navegador a = usuario("a@prueba.test");
        HttpResponse<String> r = buscar(a);
        assertEquals(200, r.statusCode(), r.body());
        assertTrue(r.body().contains("vid00000001"), r.body());
        assertTrue(a.get("/api/outliers/mis-busquedas").body().contains("vid00000001"));
        assertFalse(usuario("b@prueba.test").get("/api/outliers/mis-busquedas").body().contains("vid00000001"));
        assertEquals("/login?logout", destino(a.post("/logout")));
        assertEquals(401, a.get("/api/auth/yo").statusCode());
    }

    @Test
    void cabecerasDeSeguridad() {
        Navegador a = usuario("a@prueba.test");
        HttpResponse<String> r = a.get("/");
        String csp = r.headers().firstValue("content-security-policy").orElse("");
        assertTrue(csp.contains("script-src 'self' 'sha256-") && csp.contains("frame-ancestors 'none'"), csp);
        assertEquals("strict-origin-when-cross-origin", r.headers().firstValue("referrer-policy").orElse(""));
        // La política de contenido bloquea cualquier manejador escrito en el HTML.
        assertFalse(java.util.regex.Pattern.compile("<[a-zA-Z][^<>]*\\son[a-z]+\\s*=").matcher(r.body()).find());
        assertFalse(r.body().contains("via.placeholder"));
        a.extra.put("X-Forwarded-Proto", "https");
        assertTrue(a.get("/").headers().firstValue("strict-transport-security").isPresent());
    }

    @Test
    void puntosNoSeGastanDosVecesYSeDevuelvenSiFallaYoutube() {
        Navegador a = usuario("a@prueba.test");
        bd.update("update usuarios set puntos_restantes=1, ultima_recarga_puntos=current_date");
        List<HttpRequest> todas = IntStream.range(0, 20).mapToObj(i ->
                a.peticion("POST", "/api/outliers/buscar", "nicho=x", "application/x-www-form-urlencoded")).toList();
        List<String> cuerpos = todas.stream()
                .map(p -> a.http.sendAsync(p, HttpResponse.BodyHandlers.ofString())).toList()
                .stream().map(CompletableFuture::join).map(HttpResponse::body).toList();
        assertEquals(1, cuerpos.stream().filter(c -> c.contains("vid00000001")).count());
        assertEquals(0, entero("select puntos_restantes from usuarios"));

        bd.update("update usuarios set puntos_restantes=5, ultima_recarga_puntos=current_date");
        FALLOS_BUSQUEDA.set(1);
        assertEquals(500, buscar(a).statusCode());
        assertEquals(5, entero("select puntos_restantes from usuarios"));
    }

    @Test
    void topeDiarioDeYoutube() {
        YoutubeApiService y = new YoutubeApiService("k", "http://127.0.0.1:1", 2);
        assertTrue(y.reservarBusqueda());
        assertTrue(y.reservarBusqueda());
        assertFalse(y.reservarBusqueda());
        y.liberarBusqueda();
        assertTrue(y.reservarBusqueda());
    }

    @Test
    void unCodigoDeUnUsoNoSeGastaHastaConfirmarYDaUnSoloAcceso() throws InterruptedException {
        codigo("CARRERA", 1);
        List<Navegador> ns = IntStream.range(0, 12).mapToObj(i -> new Navegador()).toList();
        ns.parallelStream().forEach(n -> n.registrar("c" + n.ip + "@prueba.test", CLAVE, "CARRERA"));
        // Tope de 3 registros pendientes por código.
        assertEquals(3, entero("select count(*) from usuarios"));
        assertEquals(0, entero("select usos_actuales from codigos_acceso"));
        List<String> destinos = new ArrayList<>();
        for (String email : bd.queryForList("select email from usuarios", String.class)) {
            Navegador n = new Navegador();
            destinos.add(confirmar(n, token(email, "confirmar", 0), CLAVE));
        }
        assertEquals(1, destinos.stream().filter("/login?confirmada"::equals).count(), destinos.toString());
        assertEquals(2, destinos.stream().filter("/registro?sinCodigo"::equals).count(), destinos.toString());
        // Sin código no hay cuenta: siguen pendientes.
        assertEquals(2, entero("select count(*) from usuarios where confirmacion_pendiente"));
        assertEquals(1, entero("select usos_actuales from codigos_acceso"));
        assertEquals(1, entero("select count(*) from usuarios where acceso_expira_en is not null"));
    }

    @Test
    void registroNoDelataEmailsNiAceptaElDelAdminNiContrasenasFlojas() {
        usuario("a@prueba.test");
        codigo("LIBRE", 9);
        // Con un código válido: misma respuesta si la cuenta existe, si no existe o si es la del admin.
        for (String email : List.of("a@prueba.test", "z@prueba.test", "jefe@prueba.test")) {
            assertEquals("/registro?enviado", destino(new Navegador().registrar(email, CLAVE, "LIBRE")), email);
        }
        // El tope por código cuenta igual las tres: la cuarta se rechaza exista o no.
        String conCuenta = new Navegador().registrar("otro@prueba.test", CLAVE, "LIBRE").body();
        assertTrue(conCuenta.contains("demasiados registros"), conCuenta);
        for (String email : List.of("a@prueba.test", "nadie@prueba.test")) {
            String cuerpo = new Navegador().registrar(email, CLAVE, "NOEXISTE").body();
            assertTrue(cuerpo.contains("No se ha podido crear la cuenta"), cuerpo);
        }
        assertTrue(new Navegador().registrar("y@prueba.test", "password", "LIBRE").body().contains("demasiado com"));
        assertTrue(new Navegador().registrar("y@prueba.test", "x".repeat(73), "LIBRE").body().contains("demasiado larga"));
        assertEquals(2, entero("select count(*) from usuarios"));
        assertEquals(0, entero("select count(*) from usuarios where email='jefe@prueba.test'"));
    }

    @Test
    void cuentaSinConfirmarNoEntraYElEnlaceSoloSirveParaConfirmar() throws InterruptedException {
        codigo("UNO", 1);
        Navegador n = new Navegador();
        String token = registrarPendiente(n, "p@prueba.test", CLAVE, "UNO");
        // Mismo resultado que con una contraseña mala.
        assertEquals("/login?error", n.entrar("p@prueba.test", CLAVE));
        assertTrue(n.get("/confirmar?token=" + token).body().contains("name=\"password\""));
        assertEquals(1, entero("select count(*) from usuarios where confirmacion_pendiente"));
        // No vale para cambiar la contraseña, y un enlace de recuperar no vale para confirmar.
        assertEquals("200", destino(n.post("/restablecer", "token", token, "nueva", "otra-clave-nueva-9")));
        String deRecuperar = enlaces.crear(usuarios.findByEmail("p@prueba.test").orElseThrow());
        assertEquals("200", destino(confirmarRespuesta(n, deRecuperar, CLAVE)));
        String caducado = enlaces.crearConfirmacion(usuarios.findByEmail("p@prueba.test").orElseThrow(),
                System.currentTimeMillis() - 1);
        assertEquals("200", confirmar(n, caducado, CLAVE));
        assertEquals("200", confirmar(n, token + "x", CLAVE));
        assertEquals("200", confirmar(n, token, "no-es-la-clave"));
        int correos = CORREOS.size();
        n.get("/olvide");
        n.post("/olvide", "email", "p@prueba.test");
        Thread.sleep(300);
        assertEquals(correos, CORREOS.size());
        assertEquals(0, entero("select usos_actuales from codigos_acceso"));

        assertEquals("/login?confirmada", confirmar(n, token, CLAVE));
        assertEquals("/", n.entrar("p@prueba.test", CLAVE));
        assertEquals(1, entero("select usos_actuales from codigos_acceso"));
        assertEquals("200", confirmar(new Navegador(), token, CLAVE));
    }

    @Test
    void unRegistroNuevoSustituyeAlPendiente() throws InterruptedException {
        codigo("MALO", 1);
        codigo("BUENO", 1);
        String viejo = registrarPendiente(new Navegador(), "v@prueba.test", "clave-del-intruso-1", "MALO");
        Navegador dueno = new Navegador();
        String nuevo = registrarPendiente(dueno, "v@prueba.test", "clave-del-dueno-22", "BUENO");
        assertEquals(1, entero("select count(*) from usuarios"));
        assertEquals("200", confirmar(dueno, viejo, "clave-del-intruso-1"));
        assertEquals("200", confirmar(dueno, viejo, "clave-del-dueno-22"));
        assertEquals("/login?confirmada", confirmar(dueno, nuevo, "clave-del-dueno-22"));
        assertEquals("/login?error", new Navegador().entrar("v@prueba.test", "clave-del-intruso-1"));
        assertEquals("/", dueno.entrar("v@prueba.test", "clave-del-dueno-22"));
        assertEquals(0, entero("select usos_actuales from codigos_acceso where codigo='MALO'"));
        assertEquals(1, entero("select usos_actuales from codigos_acceso where codigo='BUENO'"));
    }

    @Test
    void unaCuentaConfirmadaNoSeSustituye() throws InterruptedException {
        Navegador a = usuario("a@prueba.test");
        codigo("OTRO", 1);
        int antes = CORREOS.size();
        assertEquals("/registro?enviado", destino(new Navegador().registrar("a@prueba.test", "clave-del-intruso-1", "OTRO")));
        esperarCorreo(antes, "Ya tienes cuenta");
        assertEquals("/", new Navegador().entrar("a@prueba.test", CLAVE));
        assertEquals(200, a.get("/api/auth/yo").statusCode());
        assertEquals(0, entero("select usos_actuales from codigos_acceso where codigo='OTRO'"));
    }

    @Test
    void soloSeBorranLasPendientesDeMasDe7Dias() {
        String alta = "insert into usuarios(email,password_hash,rol,puntos_restantes,fecha_registro,confirmacion_pendiente) "
                + "values(?,'h','USER',0,now() - make_interval(days => ?),?)";
        bd.update(alta, "pendiente-vieja@prueba.test", 8, true);
        bd.update(alta, "pendiente-reciente@prueba.test", 6, true);
        bd.update(alta, "confirmada@prueba.test", 400, false);
        bd.update(alta, "anterior@prueba.test", 400, null);
        limpieza.limpiarDatosAntiguos();
        assertEquals(List.of("anterior@prueba.test", "confirmada@prueba.test", "pendiente-reciente@prueba.test"),
                bd.queryForList("select email from usuarios order by email", String.class));
    }

    @Test
    void reenviarNoDelataNadaYTieneLimite() throws InterruptedException {
        usuario("hecha@prueba.test");
        codigo("UNO", 1);
        registrarPendiente(new Navegador(), "p@prueba.test", CLAVE, "UNO");
        int antes = CORREOS.size();
        for (String email : List.of("nadie@prueba.test", "hecha@prueba.test", "p@prueba.test")) {
            Navegador n = new Navegador();
            n.get("/reenviar");
            assertEquals("/reenviar?enviado", destino(n.post("/reenviar", "email", email)));
        }
        esperarCorreo(antes, "confirmar?token=");
        Thread.sleep(300);
        assertEquals(antes + 1, CORREOS.size());
        String ultimo = "";
        for (int i = 0; i < 3; i++) {
            Navegador n = new Navegador();
            n.get("/reenviar");
            assertEquals("/reenviar?enviado", destino(n.post("/reenviar", "email", "p@prueba.test")));
        }
        Thread.sleep(300);
        assertEquals(antes + 1, CORREOS.size());
        Navegador unaIp = new Navegador();
        unaIp.get("/reenviar");
        for (int i = 0; i < 6; i++) ultimo = destino(unaIp.post("/reenviar", "email", "x" + i + "@prueba.test"));
        assertEquals("/reenviar?bloqueado", ultimo);
    }

    @Test
    void correosConTrucosSeRechazanSinEnviarNada() throws InterruptedException {
        codigo("UNO", 1);
        for (String malo : List.of("x <victima@prueba.test>", "a@prueba.test,b@prueba.test", "a@prueba.test b@prueba.test",
                "\"x\"@prueba.test", "a@localhost", "a@@prueba.test", "a\r\nbcc:b@prueba.test", "x".repeat(65) + "@prueba.test")) {
            String cuerpo = new Navegador().registrar(malo, CLAVE, "UNO").body();
            assertTrue(cuerpo.contains("Email no v"), malo);
        }
        Thread.sleep(300);
        assertTrue(CORREOS.isEmpty());
        assertEquals(0, entero("select count(*) from usuarios"));
        assertTrue(Validaciones.emailValido("juan.perez+yt@sub.gmail.com"));
    }

    @Test
    void losCorreosTienenTopePorTipoYDireccion() throws InterruptedException {
        for (int i = 0; i < 25; i++) correo.enviar(CorreoService.Tipo.CONFIRMAR, "buzon@prueba.test", "a", "b");
        for (int i = 0; i < 5; i++) correo.enviar(CorreoService.Tipo.RECUPERAR, "buzon@prueba.test", "a", "b");
        // Agotar un tipo no quita el de recuperar, ni el cupo común tampoco.
        for (int i = 0; i < 80; i++) correo.enviar(CorreoService.Tipo.CONFIRMAR, "x" + i + "@prueba.test", "a", "b");
        correo.enviar(CorreoService.Tipo.RECUPERAR, "otro@prueba.test", "a", "b");
        esperarCorreo(0, "otro@prueba.test");
        assertEquals(10 + 1 + 50 + 1, CORREOS.size());
    }

    @Test
    void elEnlaceNoEnsenaElNumeroDeUsuario() throws InterruptedException {
        codigo("UNO", 1);
        String token = registrarPendiente(new Navegador(), "p@prueba.test", CLAVE, "UNO");
        assertEquals(2, token.split("\\.").length, token);
        Usuario u = usuarios.findByEmail("p@prueba.test").orElseThrow();
        assertNotEquals(enlaces.crearConfirmacion(u, 1000), enlaces.crearConfirmacion(u, 1000));
    }

    @Test
    void losErroresNoDejanDireccionesNiClavesEnElRegistro() {
        String texto = RegistroSeguro.describir(new RuntimeException(
                "403: \"you can only send to (dueno@gmail.com)\" key re_AbCd1234_efgh5678"));
        assertFalse(texto.contains("dueno@gmail.com") || texto.contains("re_AbCd"), texto);
    }

    @Test
    void sinServicioDeCorreoElRegistroEstaCerrado() {
        AuthController sinCorreo = new AuthController(null, null, null, null, null,
                new CorreoService("", "http://127.0.0.1:1", "x", 60), null);
        var modelo = new org.springframework.ui.ExtendedModelMap();
        assertEquals("registro", sinCorreo.registrar("a@prueba.test", CLAVE, "X", modelo));
        assertTrue(String.valueOf(modelo.get("error")).contains("cerrado"));
    }

    @Test
    void limiteDeIntentosEnLoginRegistroCanjeYCuenta() {
        Navegador a = usuario("a@prueba.test");
        Navegador malo = new Navegador();
        List<String> ds = new ArrayList<>();
        for (int i = 0; i < 6; i++) ds.add(malo.entrar("a@prueba.test", "mala"));
        assertEquals("/login?error", ds.get(4));
        assertEquals("/login?bloqueado", ds.get(5));

        Navegador reg = new Navegador();
        String ultimo = "";
        for (int i = 0; i < 11; i++) ultimo = destino(reg.registrar("r@prueba.test", CLAVE, "NOEXISTE"));
        assertEquals("/registro?bloqueado", ultimo);

        String canje = "";
        for (int i = 0; i < 11; i++) canje = a.post("/api/auth/canjear-codigo", "codigo", "NOEXISTE").body();
        assertTrue(canje.contains("Demasiados intentos"), canje);

        String cuenta = "";
        for (int i = 0; i < 11; i++) cuenta = destino(a.post("/cuenta/eliminar", "password", "mala"));
        assertEquals("/cuenta?bloqueado", cuenta);
        assertEquals(1, entero("select count(*) from usuarios"));
    }

    @Test
    void cambiarContrasenaCierraLasDemasSesiones() {
        Navegador a = usuario("a@prueba.test");
        Navegador otro = new Navegador();
        assertEquals("/", otro.entrar("a@prueba.test", CLAVE));
        assertEquals(200, otro.get("/api/auth/yo").statusCode());
        assertTrue(a.post("/cuenta/contrasena", "actual", "mala", "nueva", "otra-clave-larga-2").body().contains("no es correcta"));
        assertEquals("/login?cambiada", destino(a.post("/cuenta/contrasena", "actual", CLAVE, "nueva", "otra-clave-larga-2")));
        assertEquals(401, otro.get("/api/auth/yo").statusCode());
        assertEquals("/login?error", new Navegador().entrar("a@prueba.test", CLAVE));
        assertEquals("/", new Navegador().entrar("a@prueba.test", "otra-clave-larga-2"));
    }

    @Test
    void eliminarCuentaPideContrasenaYCierraTodo() {
        Navegador a = usuario("a@prueba.test");
        buscar(a);
        Navegador otro = new Navegador();
        assertEquals("/", otro.entrar("a@prueba.test", CLAVE));
        assertEquals(200, a.get("/cuenta").statusCode());
        assertTrue(a.post("/cuenta/eliminar", "password", "mala").body().contains("no es correcta"));
        assertEquals("/login?logout", destino(a.post("/cuenta/eliminar", "password", CLAVE)));
        assertEquals(0, entero("select count(*) from usuarios"));
        assertEquals(0, entero("select count(*) from video_outliers"));
        assertEquals(401, otro.get("/api/outliers/historial").statusCode());
    }

    @Test
    void datosNoValidosSeRechazan() {
        Navegador a = usuario("a@prueba.test");
        int antes = entero("select puntos_restantes from usuarios");
        assertEquals(400, a.post("/api/outliers/buscar", "nicho", "x".repeat(201)).statusCode());
        assertEquals(400, a.post("/api/outliers/buscar", "nicho", "x", "vistasMinimas", "-1").statusCode());
        assertEquals(400, a.post("/api/outliers/buscar", "nicho", "x", "tipo", "OTRO").statusCode());
        assertEquals(400, a.post("/api/outliers/buscar", "nicho", "x", "pageToken", "a b").statusCode());
        assertEquals(400, a.json("/api/outliers/analizar", "{\"videos\":[],\"proveedor\":\"GEMINI\",\"claveCliente\":\"k\"}").statusCode());
        assertEquals(antes, entero("select puntos_restantes from usuarios"));
    }

    @Test
    void analisisConIaMandaLaClaveEnCabecera() {
        Navegador a = usuario("a@prueba.test");
        String video = "{\"titulo\":\"t\",\"canal\":\"c\",\"vistas\":1,\"suscriptores\":1,\"ratio\":1,\"esShort\":false,"
                + "\"videoUrl\":\"https://www.youtube.com/watch?v=vid00000001\","
                + "\"thumbnailUrl\":\"https://img.youtube.com/vi/vid00000001/hqdefault.jpg\"}";
        HttpResponse<String> r = a.json("/api/outliers/analizar",
                "{\"videos\":[" + video + "],\"proveedor\":\"GEMINI\",\"claveCliente\":\"clave-usuario\"}");
        assertEquals(200, r.statusCode(), r.body());
        assertEquals(1, PETICIONES_IA.size());
        assertFalse(PETICIONES_IA.get(0).contains("clave-usuario"));
        assertTrue(PETICIONES_IA.get(0).endsWith("true"));
    }

    @Test
    void intensivaTerminaYRespetaPuntosYFrecuencia() throws InterruptedException {
        Navegador a = usuario("a@prueba.test");
        bd.update("update usuarios set puntos_restantes=0, ultima_recarga_puntos=current_date");
        HttpResponse<String> sin = a.post("/api/outliers/intensiva", "nicho", "prueba");
        assertEquals(429, sin.statusCode(), sin.body());
        assertTrue(PETICIONES_IA.isEmpty());

        for (int vez = 0; vez < 5; vez++) {
            bd.update("update usuarios set puntos_restantes=35");
            HttpResponse<String> r = a.post("/api/outliers/intensiva", "nicho", "prueba");
            assertEquals(200, r.statusCode(), r.body());
            String id = r.body().split("\"")[3];
            String estado = "";
            for (int i = 0; i < 100 && !estado.contains("TERMINADO"); i++) {
                Thread.sleep(100);
                estado = a.get("/api/outliers/intensiva/" + id).body();
            }
            assertTrue(estado.contains("TERMINADO") && estado.contains("vid00000001"), estado);
        }
        assertEquals(429, a.post("/api/outliers/intensiva", "nicho", "prueba").statusCode());
    }

    @Test
    void sesionCreadaEnUnaPaginaLegalTambienSeCierra() {
        Navegador a = usuario("a@prueba.test");
        Navegador intruso = new Navegador();
        assertEquals("/", intruso.entrar("a@prueba.test", CLAVE));
        String recordada = intruso.cookies.get("remember-me");
        intruso.cookies.clear();
        intruso.cookies.put("remember-me", recordada);
        intruso.get("/legal/terminos");
        intruso.cookies.remove("remember-me");
        a.post("/cuenta/contrasena", "actual", CLAVE, "nueva", "otra-clave-larga-2");
        assertEquals(401, intruso.get("/api/auth/yo").statusCode());
    }

    @Test
    void visitanteAnonimoNoCreaSesion() {
        Navegador n = new Navegador();
        n.get("/");
        n.get("/cualquiera");
        n.get("/login");
        assertFalse(n.cookies.containsKey("JSESSIONID"));
    }

    @Test
    void fechasImposiblesYCuerposEnormesSeRechazan() {
        Navegador a = usuario("a@prueba.test");
        assertEquals(400, a.post("/api/outliers/buscar", "nicho", "x", "videoDesde", "+10000-01-01").statusCode());
        assertEquals(400, a.post("/api/outliers/buscar", "nicho", "x", "canalDesde", "1900-01-01").statusCode());
        assertEquals(413, a.json("/api/outliers/historial/borrar", "[" + "1,".repeat(60_000) + "1]").statusCode());
        assertEquals(200, a.json("/api/outliers/historial/borrar", "[1,2]").statusCode());
    }

    @Test
    void elDuenoEntraAunqueAtaquenSuEmail() {
        usuario("a@prueba.test");
        Navegador dueno = new Navegador();
        assertEquals("/", dueno.entrar("a@prueba.test", CLAVE));
        for (int ip = 0; ip < 11; ip++) {
            Navegador malo = new Navegador();
            for (int i = 0; i < 5; i++) malo.entrar("a@prueba.test", "mala");
        }
        assertEquals("/login?bloqueado", new Navegador().entrar("a@prueba.test", CLAVE));
        assertEquals("/", dueno.entrar("a@prueba.test", CLAVE));
    }

    @Test
    void demasiadasPeticionesPorMinutoSeFrenan() {
        Navegador n = new Navegador();
        int ultimo = 0;
        for (int i = 0; i < 301; i++) ultimo = n.get("/login").statusCode();
        assertEquals(429, ultimo);
    }

    @Test
    void inyeccionSqlNoEntraNiRompeNada() {
        Navegador a = usuario("a@prueba.test");
        String ataque = "x@x.test\u0027 OR \u00271\u0027=\u00271";
        assertEquals("/login?error", new Navegador().entrar(ataque, "\u0027 OR 1=1--"));
        assertEquals(200, a.post("/api/outliers/buscar", "nicho", "\u0027; DROP TABLE usuarios;--").statusCode());
        assertEquals(200, a.get("/api/auth/yo").statusCode());
        assertEquals("/", new Navegador().entrar("a@prueba.test", CLAVE));
    }

    @Test
    void panelAdminPoneMaximosYCodigosLargos() {
        Navegador a = usuario("a@prueba.test");
        assertEquals(403, a.json("/api/admin/codigos", "{}").statusCode());
        bd.update("update usuarios set rol='ADMIN'");
        Navegador admin = new Navegador();
        assertEquals("/", admin.entrar("a@prueba.test", CLAVE));
        admin.get("/");
        assertEquals(400, admin.json("/api/admin/codigos", "{\"duracionDias\":9999,\"maxUsos\":1}").statusCode());
        assertEquals(400, admin.json("/api/admin/codigos", "{\"duracionDias\":7,\"maxUsos\":101}").statusCode());
        HttpResponse<String> r = admin.json("/api/admin/codigos", "{\"duracionDias\":7,\"maxUsos\":1}");
        assertTrue(r.body().matches("(?s).*\"REGALO-[A-Z2-9]{10}\".*"), r.body());
    }
}

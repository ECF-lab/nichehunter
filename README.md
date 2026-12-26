# NicheHunter — Agente de detección de vídeos outlier en YouTube

Aplicación web en **Java 17 + Spring Boot** que localiza vídeos *outlier* de YouTube —
aquellos cuyo rendimiento se dispara muy por encima de lo normal para el tamaño de su canal —
y los analiza con IA para extraer qué los hace funcionar.

Proyecto personal desarrollado de principio a fin: modelo de datos, capa de servicios,
seguridad, interfaz, contenedor y despliegue en producción.

🌐 **En producción:** [nichehunter.fyi](https://nichehunter.fyi) · beta cerrada por invitación

---

## El problema

Un creador que quiere saber qué formato funciona en su nicho tiene que revisar cientos de vídeos
a mano y comparar cada uno con la media de su canal. NicheHunter lo automatiza: consulta la
YouTube Data API, calcula la desviación de cada vídeo respecto al rendimiento habitual de su
canal, descarta el ruido y pide a un modelo de IA que explique el patrón de los que destacan.

---

## Stack

| Capa | Tecnología |
|---|---|
| Lenguaje | Java 17 |
| Framework | Spring Boot 4.2 — Web MVC, Data JPA, Security, Thymeleaf |
| Persistencia | PostgreSQL + Hibernate |
| Build | Gradle con *dependency locking* (`gradle.lockfile`) |
| Integraciones | YouTube Data API v3, Google Gemini, Resend (correo) |
| Contenedor | Docker multifase — Gradle → JRE Alpine, imágenes fijadas por digest, usuario sin privilegios |
| Despliegue | Railway |
| CI | Dependabot (Gradle y Docker) |

---

## Arquitectura

Arquitectura en capas: `Controller → Service → Repository → Entidad JPA`.

**Controladores** — `OutlierController`, `AuthController`, `AdminController`,
`IntensivaController`, `ConfirmacionController`, `RecuperacionController`, `CuentaController`,
`AnalisisController`, `LegalController`.

**Servicios** — `OutlierSearchService`, `YoutubeApiService`, `IaBusquedaService`,
`IaAnalisisService`, `BusquedaIntensivaService`, `PuntosService`, `CodigoAccesoService`,
`CorreoService`, `LimpiezaDatosJob`.

**Núcleo del dominio** — `OutlierEvaluator` decide qué vídeo es realmente un outlier.

### Funcionalidades

- **Búsqueda intensiva multi-concepto.** La IA genera frases relacionadas a partir de un tema
  y se explora el nicho en amplitud, con tope de consumo de cuota por búsqueda.
- **Análisis con IA** de los resultados seleccionados, con la salida escapada antes de pintarla.
- **Historial y colección propia.** Cada usuario conserva sus resultados y puede guardarlos o
  borrarlos de forma selectiva, sin poder tocar los de otro usuario.
- **Tarea programada de retención de datos.** `LimpiezaDatosJob` corre a diario a las 03:00:
  purga resultados con más de 30 días y cuentas sin confirmar con más de 7.
- **Sistema de cuotas por puntos**, con tope por usuario y tope global, para no agotar la cuota
  diaria de la YouTube Data API, que es compartida por todo el proyecto.
- **Registro con confirmación por correo** y recuperación de contraseña con enlaces de un solo uso.
- **Resiliencia frente a la IA**: reintentos y modelo de reserva si el principal falla.
- **Cumplimiento de los términos de la YouTube API**: textos legales y borrado de cuenta.

---

## Seguridad

El código pasó por **dos rondas de auditoría** en las que se clasificaron los hallazgos por
gravedad y se corrigieron. Lo que hay implementado hoy:

- **CSRF** con token en cookie `XSRF-TOKEN` (`csrf.spa()`), devuelto por cabecera desde el
  JavaScript y por `th:action` en los formularios Thymeleaf.
- **HSTS y cookies `Secure`** detectando el proxy de Railway (`forward-headers-strategy`).
- **Bloqueo progresivo de login** (`BloqueoProgresivo`) y **límite de peticiones**
  (`LimiteIntentosFilter`) contra fuerza bruta y abuso.
- **Sin enumeración de usuarios**: el registro no revela qué correos tienen cuenta.
- **CSP y `Referrer-Policy`**; escapado de todo lo que devuelve la IA antes de pintarlo.
- **Validación en servidor** de todos los filtros de búsqueda (`Validaciones`).
- **Operaciones atómicas** en el canje de códigos y la confirmación de cuentas, para evitar
  condiciones de carrera.
- **Usuario de base de datos con privilegios mínimos** (`db/usuario-limitado.sql`) y
  `ddl-auto=validate` en producción.
- **Timeouts** en todas las llamadas externas (`ClientesHttp`).
- **Cero credenciales en el repositorio**: todo por variable de entorno.

---

## Configuración

Ninguna clave vive en el código. Variables de entorno:

| Variable | Para qué |
|---|---|
| `YOUTUBE_API_KEY` | YouTube Data API v3 |
| `GEMINI_API_KEY` | API de Gemini |
| `RESEND_API_KEY` | Envío de correo |
| `REMEMBERME_KEY` | Clave de la cookie «recordarme» |
| `PGHOST` `PGPORT` `PGDATABASE` `PGUSER` `PGPASSWORD` | PostgreSQL |
| `DDL_AUTO` | `validate` en producción, `update` en local |
| `PORT` | Puerto (8081 por defecto en local) |

---

## Ejecutar en local

Requisitos: JDK 17 y PostgreSQL.

```bash
export YOUTUBE_API_KEY="tu_clave"
export GEMINI_API_KEY="tu_clave"
./gradlew bootRun
```

En `http://localhost:8081`.

### Docker

```bash
docker build -t nichehunter .
docker run -p 8080:8080 -e YOUTUBE_API_KEY="..." -e GEMINI_API_KEY="..." nichehunter
```

---

## Endpoints principales

| Método | Ruta | Descripción |
|---|---|---|
| `POST` | `/api/auth/registro` | Alta con código de invitación |
| `GET` `POST` | `/confirmar` | Confirmación de la cuenta por correo |
| `GET` `POST` | `/olvide` · `/restablecer` | Recuperación de contraseña |
| `POST` | `/api/auth/canjear-codigo` | Canjear código de acceso |
| `GET` | `/api/auth/yo` · `/api/auth/puntos` | Datos y puntos del usuario autenticado |
| `POST` | `/api/outliers/buscar` | Búsqueda de vídeos outlier |
| `POST` | `/api/outliers/analizar` | Análisis con IA de un resultado |
| `POST` `GET` | `/api/outliers/intensiva` | Búsqueda intensiva multi-concepto |
| `GET` `POST` | `/api/outliers/historial` | Historial y borrado selectivo |
| `GET` `POST` | `/api/outliers/mis-busquedas` | Resultados guardados y borrado |
| `GET` `POST` | `/cuenta` | Cambio de contraseña y borrado de cuenta |
| `GET` `POST` `DELETE` | `/api/admin/codigos` | Gestión de códigos de acceso (ADMIN) |
| `GET` | `/legal/privacidad` · `/legal/terminos` | Textos legales |

---

## Autor

**Elisei Cristian Flora** — [github.com/ECF-lab](https://github.com/ECF-lab)

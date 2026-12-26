# Dockerfile para desplegar NicheHunter en Railway.
# Dos fases: una para compilar el .jar y otra ligera solo para ejecutarlo.

# --- Fase 1: construir el JAR con Gradle ---
FROM gradle:8.5-jdk17-alpine@sha256:e4f3af5b65fb20115bb8d2054fea4d37e0389aa003735ca6d7b035c9c0d9fb70 AS build
WORKDIR /app

# Copiar primero los archivos de Gradle para aprovechar caché si no cambian
COPY build.gradle settings.gradle gradle.lockfile ./
COPY gradle ./gradle
COPY gradlew ./
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew

# Copiar el resto del código y construir el fat jar
COPY src ./src
RUN ./gradlew bootJar --no-daemon

# --- Fase 2: imagen ligera solo con el runtime ---
FROM eclipse-temurin:25-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89
WORKDIR /app
# La aplicación no necesita ser administrador dentro del contenedor.
RUN addgroup -S app && adduser -S app -G app
ENV LOG_FILE=/tmp/app.log

# Copiar el .jar construido en la fase anterior
COPY --from=build /app/build/libs/*.jar app.jar

# Railway asigna el puerto por la variable PORT; el JAR la lee por application.properties.
# Esta línea es informativa (no fuerza nada).
EXPOSE 8080
USER app

ENTRYPOINT ["java","-jar","/app/app.jar"]

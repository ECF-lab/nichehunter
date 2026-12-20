# Dockerfile para desplegar NicheHunter en Railway.
# Dos fases: una para compilar el .jar y otra ligera solo para ejecutarlo.

# --- Fase 1: construir el JAR con Gradle ---
FROM gradle:8.5-jdk17-alpine AS build
WORKDIR /app

# Copiar primero los archivos de Gradle para aprovechar caché si no cambian
COPY build.gradle settings.gradle ./
COPY gradle ./gradle
COPY gradlew ./
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew

# Copiar el resto del código y construir el fat jar
COPY src ./src
RUN ./gradlew bootJar --no-daemon

# --- Fase 2: imagen ligera solo con el runtime ---
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

# Copiar el .jar construido en la fase anterior
COPY --from=build /app/build/libs/*.jar app.jar

# Railway asigna el puerto por la variable PORT; el JAR la lee por application.properties.
# Esta línea es informativa (no fuerza nada).
EXPOSE 8080

ENTRYPOINT ["java","-jar","/app/app.jar"]

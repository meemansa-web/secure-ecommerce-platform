# ============================================================
# Multi-Stage Production Dockerfile for Nivora Backend (Java 21)
# ============================================================

# Stage 1: Build executable JAR
FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /workspace

# Cache dependencies cleanly before copying application source
COPY pom.xml ./
RUN mvn -B dependency:go-offline

COPY src ./src
RUN mvn -B clean package -DskipTests

# Stage 2: Minimal non-root runtime image
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Apply latest Alpine security updates
RUN apk upgrade --no-cache

# Create non-root system user and group
RUN addgroup -S nivora && adduser -S nivora -G nivora

COPY --from=build /workspace/target/*.jar /app/app.jar
RUN chown nivora:nivora /app/app.jar

ENV PORT=8080
ENV JAVA_TOOL_OPTIONS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=55.0 -XX:ReservedCodeCacheSize=64m -Xss256k -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/./urandom"
EXPOSE ${PORT}

USER nivora:nivora

HEALTHCHECK --interval=30s --timeout=5s --start-period=45s --retries=3 \
  CMD wget -qO- "http://127.0.0.1:${PORT}/actuator/health/readiness" >/dev/null 2>&1 || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]

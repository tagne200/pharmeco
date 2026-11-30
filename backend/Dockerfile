# syntax=docker/dockerfile:1.7
# ---- Build -------------------------------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
# Certificats racine supplémentaires optionnels (proxy d'entreprise ou antivirus qui inspecte le TLS).
# Déposez des fichiers *.crt dans backend/.build-certs/ ; ils ne sont jamais versionnés.
COPY .build-certs/ /tmp/certs/
RUN for c in /tmp/certs/*.crt; do \
      [ -f "$c" ] && keytool -importcert -noprompt -cacerts -storepass changeit -alias "$(basename "$c")" -file "$c"; \
    done; true
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline
COPY src src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests package

# ---- Runtime -----------------------------------------------------------------------------------
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S mediflux && adduser -S mediflux -G mediflux
WORKDIR /app
COPY --from=build /app/target/mediflux.jar app.jar
USER mediflux
EXPOSE 8080
ENV TZ=Africa/Douala
HEALTHCHECK --interval=15s --timeout=3s --start-period=40s --retries=5 \
  CMD wget -qO- http://127.0.0.1:8080/actuator/health/readiness | grep -q UP || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-Duser.timezone=UTC", "-jar", "app.jar"]

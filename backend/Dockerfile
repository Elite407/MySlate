# ============================================================
# Stage 1 – BUILD
# Use the official Maven image with Java 21 (Eclipse Temurin)
# to compile the project and produce the fat JAR.
# ============================================================
FROM maven:3.9-eclipse-temurin-21 AS builder

# Set a consistent working directory inside the build container
WORKDIR /app

# --- Dependency caching layer ---
# Copy only the POM first so that Docker can cache the downloaded
# dependencies as a separate layer.  They are re-downloaded only
# when pom.xml itself changes.
# Libraries come from Google's copy of Maven Central first, and from Central itself if that fails.
COPY pom.xml maven-mirror.xml ./
RUN mvn dependency:go-offline -B -s maven-mirror.xml || mvn dependency:go-offline -B

# --- Source copy & build ---
# Now copy the rest of the source and build the JAR.
# If application.properties is absent (due to .gitignore),
# copy application.properties.example to populate baseline keys.
COPY src ./src
RUN if [ ! -f src/main/resources/application.properties ]; then \
        cp src/main/resources/application.properties.example src/main/resources/application.properties; \
    fi
RUN (mvn package -DskipTests -B -s maven-mirror.xml || mvn package -DskipTests -B) \
    && java -Djarmode=tools -jar target/backend-0.0.1-SNAPSHOT.jar extract --destination target/extracted

# ============================================================
# Stage 2 – RUNTIME
# Use a minimal Eclipse Temurin 21 JRE-only image.
# ============================================================
FROM eclipse-temurin:21-jre-alpine

# Create a non-root user for security best practice
RUN addgroup -S appgroup && adduser -S appuser -G appgroup

WORKDIR /app

# Copy the application unpacked: libraries first, because they change less often
COPY --from=builder /app/target/extracted/lib ./lib
COPY --from=builder /app/target/extracted/backend-0.0.1-SNAPSHOT.jar app.jar

# Start once without a database and keep the loaded classes in app.jsa (class data sharing), so a waking
# server reads them instead of loading every class again. If this ever fails, the server still starts, only slower.
RUN SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:1/none SPRING_DATASOURCE_USERNAME=none SPRING_DATASOURCE_PASSWORD=none \
    java -XX:ArchiveClassesAtExit=app.jsa -XX:TieredStopAtLevel=1 -Dspring.context.exit=onRefresh \
         -Dspring.flyway.enabled=false -Dspring.jpa.hibernate.ddl-auto=none \
         -Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
         -jar app.jar > /tmp/cds.log 2>&1 \
    || { echo "WARNING: no class archive, start-up will be slow"; tail -20 /tmp/cds.log; }; rm -f /tmp/cds.log

# Create writable uploads directory and change ownership to the non-root user
RUN mkdir -p /app/uploads && chown -R appuser:appgroup /app/uploads

USER appuser

# Expose the port the Spring Boot app listens on.
# The actual port is controlled by the PORT env var (default 8080).
EXPOSE 8080

# ============================================================
# Environment variables – override ALL sensitive values at
# runtime.  Default values below are safe placeholders only;
# NEVER use them in production.
# ============================================================
ENV SPRING_DATASOURCE_URL=""
ENV SPRING_DATASOURCE_USERNAME=""
ENV SPRING_DATASOURCE_PASSWORD=""
ENV JWT_SECRET=""
ENV JWT_EXPIRATION_MS="86400000"
ENV PORT="8080"
ENV FRONTEND_URL=""
ENV PUBLIC_API_URL=""

# Run the application
# TieredStopAtLevel=1: compile quickly rather than perfectly. On a small share of one CPU, the second
# compiler costs more at start-up than it gives back.
ENTRYPOINT ["java", "-XX:TieredStopAtLevel=1", "-XX:SharedArchiveFile=app.jsa", "-jar", "app.jar"]


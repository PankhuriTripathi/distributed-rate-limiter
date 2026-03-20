# --- Build stage ---
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace

# Copy parent pom + all module poms first (layer-cache friendly)
COPY pom.xml .
COPY common/pom.xml common/pom.xml
COPY gateway-core/pom.xml gateway-core/pom.xml
COPY config-service/pom.xml config-service/pom.xml
COPY audit-consumer/pom.xml audit-consumer/pom.xml

# Download dependencies (cached unless poms change)
RUN mvn dependency:go-offline -pl common,gateway-core -am -q

# Copy source and build
COPY common/src common/src
COPY gateway-core/src gateway-core/src
RUN mvn clean package -pl common,gateway-core -am -Dmaven.test.skip=true -q

# --- Runtime stage ---
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

# Non-root user for security
RUN addgroup -S appgroup && adduser -S appuser -G appgroup
USER appuser

COPY --from=build /workspace/gateway-core/target/gateway-core-*.jar app.jar

EXPOSE 8080

# JVM flags tuned for container awareness:
#   UseContainerSupport  — respects cgroup memory limits
#   MaxRAMPercentage     — uses 75% of container RAM for heap
#   ExitOnOutOfMemoryError — fail fast rather than limp with OOM
ENTRYPOINT ["java", \
  "-XX:+UseContainerSupport", \
  "-XX:MaxRAMPercentage=75.0", \
  "-XX:+ExitOnOutOfMemoryError", \
  "-jar", "app.jar"]

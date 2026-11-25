# One parameterized image for every Aulara service. Jars are built on the host first
# (fast, cache-friendly):   ./mvnw -B package -DskipTests
# then:                     docker compose build   (passes SERVICE per compose service)
FROM eclipse-temurin:25-jre
ARG SERVICE
WORKDIR /app
COPY ${SERVICE}/target/*.jar app.jar
# Sensible ceiling so nine JVMs coexist on a laptop; override with JAVA_TOOL_OPTIONS.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=25.0"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

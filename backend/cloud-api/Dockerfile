FROM maven:3.9-eclipse-temurin-17-alpine AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B package -DskipTests

FROM eclipse-temurin:17-jre-alpine
RUN addgroup -S appgroup && adduser -S appuser -G appgroup
WORKDIR /app
COPY --from=build /app/target/cloud-api-0.1.0-SNAPSHOT.jar app.jar
RUN chown appuser:appgroup app.jar

USER appuser

ENV PORT=8080
ENV DB_SCHEMA_PREFIX=prod_
ENV JAVA_TOOL_OPTIONS="-XX:+UseContainerSupport -XX:InitialRAMPercentage=20.0 -XX:MaxRAMPercentage=50.0 -XX:+UseSerialGC -Xss384k -XX:MaxMetaspaceSize=96m -XX:ReservedCodeCacheSize=48m -Djava.security.egd=file:/dev/./urandom"

EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=25s --retries=3 \
  CMD wget -qO- "http://127.0.0.1:${PORT}/api/health" >/dev/null || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]

# syntax=docker/dockerfile:1.7
FROM eclipse-temurin:21-jdk-alpine AS builder
WORKDIR /workspace

COPY mvnw pom.xml ./
COPY .mvn .mvn
COPY common-proto/pom.xml common-proto/pom.xml
COPY common-events/pom.xml common-events/pom.xml
COPY api-gateway/pom.xml api-gateway/pom.xml
COPY player-service/pom.xml player-service/pom.xml
COPY match-service/pom.xml match-service/pom.xml
COPY statistics-service/pom.xml statistics-service/pom.xml
COPY leaderboard-service/pom.xml leaderboard-service/pom.xml
COPY achievement-service/pom.xml achievement-service/pom.xml

COPY common-proto common-proto
COPY common-events common-events
COPY leaderboard-service leaderboard-service

RUN ./mvnw -B -pl leaderboard-service -am -DskipTests package \
    && java -Djarmode=tools -jar leaderboard-service/target/leaderboard-service-*.jar extract --layers --launcher --destination /workspace/extracted

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S appgroup && adduser -S appuser -G appgroup
WORKDIR /app

COPY --from=builder --chown=appuser:appgroup /workspace/extracted/dependencies/ ./
COPY --from=builder --chown=appuser:appgroup /workspace/extracted/spring-boot-loader/ ./
COPY --from=builder --chown=appuser:appgroup /workspace/extracted/snapshot-dependencies/ ./
COPY --from=builder --chown=appuser:appgroup /workspace/extracted/application/ ./

USER appuser
EXPOSE 8084 9084
ENV JAVA_OPTS="-Xms128m -Xmx256m -XX:+ExitOnOutOfMemoryError"

HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=5 \
    CMD wget -qO- http://localhost:8084/actuator/health/readiness | grep -q '"status":"UP"' || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS org.springframework.boot.loader.launch.JarLauncher"]

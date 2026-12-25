# syntax=docker/dockerfile:1.7
# Build context: thư mục gốc monorepo (docker build -f notification-service/Dockerfile .)

# ---- Stage 1: build bằng JDK 21 + Gradle wrapper ----
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle gradle.properties ./
COPY gradle ./gradle
COPY config ./config
COPY common-observability ./common-observability
COPY notification-service ./notification-service
RUN --mount=type=cache,target=/root/.gradle,sharing=locked \
    chmod +x gradlew \
    && ./gradlew --no-daemon :notification-service:bootJar -x test -x checkstyleMain -x checkstyleTest

# ---- Stage 2: runtime chỉ gồm JRE, chạy bằng user không phải root ----
FROM eclipse-temurin:21-jre-alpine AS runtime
RUN addgroup -S -g 10001 app && adduser -S -u 10001 -G app -H -h /app -s /sbin/nologin app
WORKDIR /app
COPY --from=build --chown=app:app /workspace/notification-service/build/libs/app.jar /app/app.jar

ENV JAVA_OPTS="-XX:MaxRAMPercentage=60.0 -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/./urandom"
USER 10001:10001
EXPOSE 8086 9086

HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=5 \
    CMD wget -qO /dev/null http://127.0.0.1:9086/actuator/health || exit 1

# exec để JVM nhận SIGTERM trực tiếp → graceful shutdown
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]

# Runtime image: build the jar on the host first:
#   cd services/api && ./mvnw -DskipTests package
# This keeps the Docker build offline-friendly (no Maven Central access inside).
FROM alpine:3.19

RUN apk add --no-cache openjdk17-jre-headless \
    && addgroup -S -g 10001 worktrail \
    && adduser -S -u 10001 -G worktrail -h /app -s /sbin/nologin worktrail

WORKDIR /app
COPY target/worktrail-api-0.0.1-SNAPSHOT.jar /app/app.jar

USER worktrail
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/app.jar"]

# Build from the repository root:
#   docker build -f server/Dockerfile -t chat-better-ng .
FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /build/server
COPY server/pom.xml ./pom.xml
RUN mvn -B -q dependency:go-offline
COPY client /build/client
COPY server/src ./src
RUN mvn -B -q -DskipTests package

FROM eclipse-temurin:17-jre-alpine
RUN apk add --no-cache curl \
    && addgroup -S app \
    && adduser -S -G app app
WORKDIR /app
COPY --from=build /build/server/target/chat-better-server.jar /app/app.jar
RUN mkdir -p /app/data && chown -R app:app /app
USER app
EXPOSE 8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:+UseG1GC"
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=5 \
  CMD curl -fsS http://localhost:8080/actuator/health || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]

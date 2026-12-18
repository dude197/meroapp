FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY gradle gradle
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY src/main src/main
RUN sed -i 's/\r$//' gradlew && bash gradlew --no-daemon installDist

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/build/install/mero-backend/ ./
RUN mkdir -p /app/data/uploads && chown -R 10001:10001 /app/data && chmod +x bin/mero-backend
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["/app/bin/mero-backend"]

# Build context: repository root (see compose.yaml).
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle.kts ./
COPY gradle gradle
RUN ./gradlew --version --no-daemon
COPY libs libs
COPY services services
RUN ./gradlew :services:orders:bootJar --no-daemon -x test

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 orders
USER orders
WORKDIR /app
COPY --from=build /src/services/orders/build/libs/orders.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

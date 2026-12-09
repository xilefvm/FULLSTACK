# Backend Nominarix: build multietapa (Maven + JDK 21) y runtime JRE mínimo.
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q clean package -DskipTests

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S nominarix && adduser -S nominarix -G nominarix \
 && mkdir -p /app/data/input /app/data/reports \
 && chown -R nominarix:nominarix /app/data
COPY --from=build /build/target/nominarix-batch-1.0.0-SNAPSHOT.jar app.jar
USER nominarix
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

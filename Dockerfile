# Multi-stage parameterized Dockerfile for tenant-service, gateway-service, and usage-service
FROM maven:3.9.9-eclipse-temurin-21-alpine AS build
WORKDIR /app

COPY pom.xml ./
COPY common common
COPY tenant-service tenant-service
COPY gateway-service gateway-service
COPY usage-service usage-service

ARG SERVICE=gateway-service
RUN mvn -B -pl ${SERVICE} -am package -DskipTests && \
    cp ${SERVICE}/target/${SERVICE}-*.jar /app/app.jar

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S app && adduser -S app -G app
USER app
COPY --from=build /app/app.jar app.jar
ENV JAVA_TOOL_OPTIONS="-Duser.timezone=UTC"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

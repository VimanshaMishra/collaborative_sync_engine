# syntax=docker/dockerfile:1

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./
RUN mvn -B -q -DskipTests dependency:go-offline
COPY src ./src
RUN mvn -B -q -DskipTests package

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S collab && adduser -S collab -G collab
WORKDIR /app
COPY --from=build /workspace/target/*.jar /app/app.jar
USER collab
EXPOSE 8080
# JAVA_MAX_RAM_PERCENTAGE and JAVA_OPTS let small hosts (for example Render's
# 512 MB plan) override the defaults without changing the image.
ENV JAVA_MAX_RAM_PERCENTAGE=75
ENTRYPOINT ["sh", "-c", "exec java ${JAVA_OPTS:-} -XX:MaxRAMPercentage=${JAVA_MAX_RAM_PERCENTAGE} -XX:+ExitOnOutOfMemoryError -jar /app/app.jar"]

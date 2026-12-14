FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY pom.xml .
COPY bee-flow-core/pom.xml bee-flow-core/pom.xml
COPY bee-flow-spring-boot-starter/pom.xml bee-flow-spring-boot-starter/pom.xml
COPY bee-flow-server/pom.xml bee-flow-server/pom.xml
RUN mvn -B -q dependency:go-offline

COPY bee-flow-core/src bee-flow-core/src
COPY bee-flow-spring-boot-starter/src bee-flow-spring-boot-starter/src
COPY bee-flow-server/src bee-flow-server/src
RUN mvn -B -q -pl bee-flow-server -am package -DskipTests

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S beeflow && adduser -S beeflow -G beeflow
COPY --from=build /workspace/bee-flow-server/target/bee-flow-server-*.jar /app/bee-flow-server.jar
USER beeflow
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --retries=10 \
  CMD wget -qO- http://localhost:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "/app/bee-flow-server.jar"]

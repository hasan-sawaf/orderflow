# syntax=docker/dockerfile:1

FROM amazoncorretto:27-alpine AS build
WORKDIR /app

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw dependency:go-offline -B

COPY src/ src/
RUN ./mvnw package -DskipTests -B

FROM amazoncorretto:27-alpine AS runtime
WORKDIR /app

RUN addgroup -S orderflow && adduser -S orderflow -G orderflow
COPY --from=build /app/target/orderflow-*.jar app.jar
RUN chown orderflow:orderflow app.jar

USER orderflow
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=25s --retries=3 \
  CMD wget -qO- http://localhost:8080/actuator/info || exit 1

ENTRYPOINT ["java", "-jar", "app.jar"]

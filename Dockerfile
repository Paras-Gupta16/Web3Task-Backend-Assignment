FROM maven:3.9-eclipse-temurin-17 AS build

WORKDIR /app

COPY Backend_Intern/pom.xml ./pom.xml
COPY Backend_Intern/src ./src

RUN mvn -B -DskipTests package

FROM eclipse-temurin:17-jre

WORKDIR /app

COPY --from=build --chown=10001:10001 /app/target/Backend_Intern-0.0.1-SNAPSHOT.jar app.jar

USER 10001:10001

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/app.jar"]

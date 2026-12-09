FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q dependency:go-offline
RUN mvn -q dependency:get -Dartifact=org.apache.maven.surefire:surefire-junit-platform:3.5.4
COPY src ./src
RUN mvn -q package -DskipTests

FROM maven:3.9.9-eclipse-temurin-21
WORKDIR /app
COPY --from=build /root/.m2 /root/.m2
COPY --from=build /app/target/governed-sdlc-orchestrator-1.0.0.jar app.jar
COPY sample-templates ./sample-templates
EXPOSE 8080
ENV RUN_REAL_MAVEN_TESTS=true
ENTRYPOINT ["java", "-jar", "app.jar"]

FROM maven:3.9-eclipse-temurin-25-noble AS build
ARG APP_DIR
WORKDIR /build
COPY ["${APP_DIR}/pom.xml", "./pom.xml"]
COPY ["${APP_DIR}/src/main/", "./src/main/"]
RUN --mount=type=cache,target=/root/.m2 mvn -B -Dmaven.test.skip=true package \
    && mv target/*.jar /build/app.jar

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /build/app.jar ./app.jar
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

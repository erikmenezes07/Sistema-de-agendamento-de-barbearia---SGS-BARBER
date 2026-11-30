FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
COPY src src
COPY frontend frontend
RUN mvn -B -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/target/sgsbarber-0.0.1-SNAPSHOT.jar app.jar
RUN useradd -r -u 10001 appuser
USER appuser
ENV SPRING_PROFILES_ACTIVE=render
EXPOSE 10000
ENTRYPOINT ["java","-Xmx256m","-XX:MaxMetaspaceSize=128m","-jar","/app/app.jar"]

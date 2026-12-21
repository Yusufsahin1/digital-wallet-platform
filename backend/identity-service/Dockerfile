FROM eclipse-temurin:21-jdk AS build

WORKDIR /build
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY src/ src/
RUN --mount=type=cache,id=digital-wallet-maven,target=/root/.m2,sharing=locked \
    sh ./mvnw -B -ntp -DskipTests package

FROM eclipse-temurin:21-jre

WORKDIR /app
COPY --from=build /build/target/identity-service-*.jar app.jar

ENV SERVER_ADDRESS=0.0.0.0
EXPOSE 8081
USER 10001:10001

ENTRYPOINT ["java", "-jar", "app.jar"]

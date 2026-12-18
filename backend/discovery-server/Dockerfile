FROM eclipse-temurin:21-jre

WORKDIR /app
COPY target/discovery-server-*.jar app.jar

ENV SERVER_ADDRESS=0.0.0.0
EXPOSE 8761
USER 10001:10001

ENTRYPOINT ["java", "-jar", "app.jar"]

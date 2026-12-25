FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B dependency:go-offline
COPY src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd -r -u 10001 appuser
COPY --from=build /app/target/banking-operations-agent-0.2.0.jar /app/app.jar
USER appuser
ENV PORT=10000
EXPOSE 10000
ENTRYPOINT ["sh","-c","echo Starting banking agent on port $PORT; exec java -XX:TieredStopAtLevel=1 -Dserver.address=0.0.0.0 -Dserver.port=$PORT -Dlogging.level.org.springframework.context.annotation.ConfigurationClassPostProcessor=DEBUG -Dlogging.level.org.springframework.boot.web.embedded.tomcat=DEBUG -Xlog:gc=info -jar /app/app.jar"]

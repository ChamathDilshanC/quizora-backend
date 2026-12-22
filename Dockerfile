# Container image for the Quizora AI backend (API and worker).
# Author: ChamathDilshanC | Created: 2026-12-09 | Last Modified: 2026-12-16

FROM eclipse-temurin:24-jdk-noble AS build
WORKDIR /src
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN ./mvnw -B -q dependency:go-offline
COPY src/ src/
# Tests and format checks run in CI before the image is built.
RUN ./mvnw -B -q package -DskipTests -Dspotless.check.skip=true \
 && java -Djarmode=tools -jar target/quizora-backend.jar extract --layers --destination /extracted

FROM eclipse-temurin:24-jre-noble
# The base image is rebuilt less often than Ubuntu publishes security fixes, so install the pending ones here.
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y --no-install-recommends \
 && rm -rf /var/lib/apt/lists/*
RUN useradd --system --uid 10001 --no-create-home quizora
WORKDIR /app
# Dependencies change rarely, so they get their own layers.
COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
COPY --from=build /extracted/application/ ./
USER 10001
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "quizora-backend.jar"]

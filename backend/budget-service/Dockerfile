FROM eclipse-temurin:17-jre-jammy

RUN apt-get update && apt-get install -y --no-install-recommends wget && rm -rf /var/lib/apt/lists/*

# Sin root dentro del contenedor (auditoria 2026-12-05).
RUN useradd --system --uid 10001 --no-create-home app

WORKDIR /app

COPY target/budget-service-0.0.1-SNAPSHOT.jar app.jar

EXPOSE 8823

USER app

CMD ["java", "-jar", "app.jar"]

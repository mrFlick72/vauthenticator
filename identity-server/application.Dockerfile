FROM alpine:latest AS security_provider
RUN addgroup -S application \
    && adduser -S application -G application

FROM amazoncorretto:25.0.5-al2023

COPY --from=security_provider /etc/passwd /etc/passwd
USER application

ADD ../target/vauthenticator-identity.jar /usr/local/vauthenticator-identity/
ADD ../target/otel /usr/local/vauthenticator-identity/otel/

# off until a collector is configured: see platform/docs/telemetry.md
ENV OTEL_JAVAAGENT_ENABLED=false \
    OTEL_JAVAAGENT_EXTENSIONS=/usr/local/vauthenticator-identity/otel/vauthenticator-otel-extension.jar \
    OTEL_SERVICE_NAME=vauthenticator-identity

VOLUME /var/log/onlyone-portal

WORKDIR /usr/local/vauthenticator-identity/

CMD ["java", "-javaagent:otel/opentelemetry-javaagent.jar", "-jar", "vauthenticator-identity.jar"]

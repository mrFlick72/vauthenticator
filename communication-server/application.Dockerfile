FROM alpine:latest AS security_provider
RUN addgroup -S application \
    && adduser -S application -G application

FROM amazoncorretto:25.0.5-al2023

COPY --from=security_provider /etc/passwd /etc/passwd
USER application

ADD ../target/vauthenticator-communication.jar /usr/local/vauthenticator-communication/
ADD ../target/otel /usr/local/vauthenticator-communication/otel/

# off until a collector is configured: see platform/docs/telemetry.md
# the agent has no span of its own for an email sent, so it makes one of the method that sends it
ENV OTEL_JAVAAGENT_ENABLED=false \
    OTEL_JAVAAGENT_EXTENSIONS=/usr/local/vauthenticator-communication/otel/vauthenticator-otel-extension.jar \
    OTEL_SERVICE_NAME=vauthenticator-communication \
    OTEL_INSTRUMENTATION_METHODS_INCLUDE=com.vauthenticator.communication.adapter.email.javamail.JavaMailEMailDelivery[deliver]

VOLUME /var/log/onlyone-portal

WORKDIR /usr/local/vauthenticator-communication/

CMD ["java", "-javaagent:otel/opentelemetry-javaagent.jar", "-jar", "vauthenticator-communication.jar"]
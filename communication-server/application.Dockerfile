FROM alpine:latest AS security_provider
RUN addgroup -S application \
    && adduser -S application -G application

FROM amazoncorretto:25.0.5-al2023

COPY --from=security_provider /etc/passwd /etc/passwd
USER application

ADD ../target/vauthenticator-communication.jar /usr/local/vauthenticator-communication/

VOLUME /var/log/onlyone-portal

WORKDIR /usr/local/vauthenticator-communication/

CMD ["java", "-jar", "vauthenticator-communication.jar"]
# Local Tenant Installer

VAuthenticator needs of a lot of infrastructure to run: postgres, redis, kms and Kafka, plus the communication server (`communication-server/`) with its email server and sns. It can be a barrier to adopt VAuthenticator.
That's way we provide one docker compose with all the needed infrastructure and an actuator endpoint to provision a new tenant, the default credentials are below:

- default admin client application for M2M:
    - username: admin
    - password: secret
- default client application for configure the sso login for the admin ui:
    - username: vauthenticator-management-ui
    - password: secret
    - to require MFA at login, give it both `mfa:always` and `mfa:enrollment`; with `mfa:always` alone the MFA page cannot list the devices and every code is rejected (see [mfa.md](../docs/mfa.md))
- default admin user
    - link: http://local.management.vauthenticator.com:8085/secure/admin/index
    - username: admin@email.com
    - password: secret!
    - the new user, created by the identity server's tenant setup, need to be verified, it will make the user usable and its email a valid MFA device, required to login to the management ui
- the admin user and the management ui URLs above are defaults: the `tenant-setup` properties of the identity server and of the authorization server change them (see the identity server's [management.md](../../identity-server/docs/management.md) for the admin user and the authorization server's [management.md](../docs/management.md) for the URLs)

The [docker-compose.yml](docker-compose.yml) runs PostgreSQL, LocalStack, Redis, MailHog (http://localhost:8025), Kafka, Grafana (http://localhost:3000), the communication server, configured by [communication-server.yml](communication-server.yml), and the identity server (`identity-server/`, ports 9097 and 9098; the authorization server asks it about accounts), configured by [identity-server.yml](identity-server.yml). The authorization server runs on the host.

From the repo root, build the servers, then start the stack (run both commands again after pulling, or after changing the communication or the identity server; an environment created before the identity server also needs [its database](#the-databases)):

```shell
./mvnw package -DskipTests -pl auth-server,communication-server,identity-server -am
docker compose -f auth-server/local/docker-compose.yml up -d --build
```

Start the authorization server from `auth-server`, with the local configuration and dummy AWS credentials for LocalStack:

```shell
AWS_ACCESS_KEY_ID=local AWS_SECRET_ACCESS_KEY=local AWS_REGION=eu-central-1 \
  java -jar target/vauthenticator.jar --spring.config.additional-location=file:local/application.yml
```

The identity and communication servers run in containers and read the keys of the authorization server at `host.docker.internal:9090`. The firewall of the host has to let the containers reach that port: if it does not, every login says that the service is not available, and the accounts, roles and templates answer `500`. With `ufw`, for Docker's default networks: `sudo ufw allow from 172.16.0.0/12 to any port 9090 proto tcp`.

Then provision a default local tenant, the communication server first: creating the admin user sends a welcome email, which needs its template in place.

```shell
curl -X POST http://localhost:9096/actuator/tenant-setup
curl -X POST http://localhost:9098/actuator/tenant-setup
curl -X POST http://local.api.vauthenticator.com:9091/actuator/tenant-setup
```

### The databases

The database schemas are loaded on an empty database only: the authorization server's, and the identity server's into a database of its own, `identity` ([identity-database.sql](identity-database.sql)). On an environment created before the identity server, create it once, after `up -d`:

```shell
docker compose -f auth-server/local/docker-compose.yml exec postgres psql -U postgres -v ON_ERROR_STOP=1 -f /docker-entrypoint-initdb.d/identity-database.sql
```

If it answers that the database already exists, there is nothing to do, unless an earlier run failed half way: then drop the database `identity` and run it again.

The email and SMS templates are kept in the `communication-documents` volume, which `docker compose down -v` deletes.

## Telemetry

The communication and identity servers send their traces, metrics and logs to the Grafana of the stack, http://localhost:3000 (no login).
To have the authorization server's too, start it with the agent the build left in `target/otel`:

```shell
AWS_ACCESS_KEY_ID=local AWS_SECRET_ACCESS_KEY=local AWS_REGION=eu-central-1 \
OTEL_SERVICE_NAME=vauthenticator OTEL_EXPORTER_OTLP_ENDPOINT=http://localhost:4318 \
OTEL_JAVAAGENT_EXTENSIONS=target/otel/vauthenticator-otel-extension.jar \
SPRING_AUTOCONFIGURE_EXCLUDE=org.springframework.boot.data.redis.autoconfigure.observation.LettuceObservationAutoConfiguration \
  java -javaagent:target/otel/opentelemetry-javaagent.jar -jar target/vauthenticator.jar --spring.config.additional-location=file:local/application.yml
```

In Grafana's *Explore*:

- **Tempo** has the traces: search by service, `vauthenticator`, `vauthenticator-communication` or `vauthenticator-identity`
- **Loki** has the logs: `{service_name="vauthenticator"}`. Each line has its trace id, so this is where to find one person's request
- **Prometheus** has the metrics

See `platform/docs/telemetry.md` for what is sent and what never is.

# local host config

add on your local hosts file the following configurations

    ```
    127.0.0.1   local.api.vauthenticator.com
    127.0.0.1   local.management.vauthenticator.com
    ```

### ui local environment
In order to make simple the ui assets build for local development take in consideration to enable the following spring configuration properties:

```yaml
  document:
    engine: file-system
    fs-base-path: dist
```

The tenant setup (`POST /actuator/tenant-setup`) saves the Default Pages into this storage, as on any other tenant. The email and SMS templates are the communication server's: its own tenant setup saves them. The pages are built into the jar by Maven (`frontend-maven-plugin`, Node is installed by the build); `-Dskip.npm` skips them for backend-only runs.

While working on a page, ```build-frontend.sh``` rebuilds the pages through Maven and copies them into `dist`, without running the tenant setup again.

## Installation in a NON AWS Environment 

Postgres and plain java key management is an available option

Postgres is always the persistence. The only available profile is
- kms to let to use kms as kay manager a plain java implementation is used otherwise

See [profiles.md](../docs/profiles.md) for the datasource and the optional cache.
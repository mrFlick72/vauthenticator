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
    - the new user created by the tenant setup actuator endpoint need to be verified, it will make the user usable and will setup the required MFA to login to the management ui
- the admin user and the management ui URLs above are defaults: the `tenant-setup` properties change them (see [management.md](../docs/management.md))

In order to have all the needed infrastructure you can avail on the [docker-compose.yml](..%2Fdocker-compose.yml)`, while the endpoint to provision a default local tenant is like below

```shell

curl -X POST http://local.api.vauthenticator.com:9091/actuator/tenant-setup

```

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

The tenant setup (`POST /actuator/tenant-setup`) saves the Default Pages into this storage, as on any other tenant. The email and SMS templates are the communication server's: run its tenant setup first (`communication-server/README.md`). The pages are built into the jar by Maven (`frontend-maven-plugin`, Node is installed by the build); `-Dskip.npm` skips them for backend-only runs.

While working on a page, ```build-frontend.sh``` rebuilds the pages through Maven and copies them into `dist`, without running the tenant setup again.

## Installation in a NON AWS Environment 

Postgres and plain java key management is an available option

Postgres is always the persistence. The only available profile is
- kms to let to use kms as kay manager a plain java implementation is used otherwise

See [profiles.md](../docs/profiles.md) for the datasource, protected roles and the optional caches.
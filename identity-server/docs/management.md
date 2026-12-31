# Management

Actuator endpoints for operators: the Tenant Setup and the clean-up of expired Tickets.

## Never expose this port outside the cluster

The actuator has **no authentication**: whoever reaches its port can call what is exposed on it, and the Tenant Setup
creates an Administrator. What protects it:

- it listens on a port of its own, 8081 (`management.server.port`), and nothing is served under `/actuator` on the API
  port. Do not set it to the API port, and **never expose this port outside the cluster**: publish only the API port in
  the Service and route only `/api/**` from outside;
- the endpoints below exist only when the management port differs from the API port. With one port for both they answer
  `404`, exposed or not;
- only `health` is exposed by default. The endpoints below answer `404` until they are exposed:

```yaml
management:
  endpoints:
    web:
      exposure:
        include: "health,tenant-setup,database-clean-up"
```

## Tenant Setup

`POST /actuator/tenant-setup`, empty body, `204`.

Creates the roles `ROLE_USER`, which every signup needs, and `VAUTHENTICATOR_ADMIN`, and the first Administrator. The
account has both roles, is enabled, unlocked and has a verified email, so no verification link is issued. It is
published as `AccountSignedUp` with the client app id `admin`, the event a welcome email is sent for; nothing
subscribes to this server's events yet.

Each server has its own Tenant Setup. Run them in this order: communication server, identity server, authorization
server.

Run it on a new tenant only, **never on a database that already has accounts**: with another configured email, a second
call answers `204` and creates another Administrator.

With the same email a second call answers `500` and leaves the account as it is: the password is refused as already
used, or the account as already existing, if the password has changed since or reuse prevention is off. The two roles
are saved again first, so their descriptions are reset.

If the call fails part way:

- the password policy refuses the password: the roles stay, no account is created, and a rerun with a password it accepts
  works;
- storing the password history fails: the account exists, and a rerun is refused.

If the broker is down, the call fails after the account is stored: the Administrator exists, its sign-up may
not be published, and running the setup again is refused.

| Property | Default | Notes |
|---|---|---|
| `tenant-setup.admin-account.email` | `admin@email.com` | also the username |
| `tenant-setup.admin-account.password` | `secret!` | the password policy applies, as on signup: a password it rejects fails the setup. Do not use `${` in it: Spring resolves `${...}` as a placeholder |
| `tenant-setup.admin-account.first-name` | `Admin` | |
| `tenant-setup.admin-account.last-name` | empty | |
| `tenant-setup.admin-account.birth-date` | not set | `yyyy-MM-dd` |
| `tenant-setup.admin-account.phone` | not set | `<country prefix> <prefix> <number>` or `<prefix> <number>`, e.g. `+39 333 1234567` |
| `tenant-setup.admin-account.locale` | not set | a language tag, e.g. `it-IT` |

Each property falls back on its own default: setting the email but not the password creates that account with
`secret!`. A birth date, phone or locale that does not parse stops the server at startup, naming the property.

## Clean-up of expired Tickets

`POST /actuator/database-clean-up`, empty body, `204`.

Deletes the expired Tickets. They can already not be redeemed (`auth-server/docs/adr/0014`), so this only removes the
rows. Nothing runs it on a schedule.

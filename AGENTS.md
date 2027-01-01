This repository is a monorepo with 8 projects:

- platform -> the starting point of every VAuthenticator application: the shared parent POM and the jar of mechanisms the servers are built on
- auth-server -> Kotlin OAuth2/OIDC Authorization Server: login, sessions, client apps, tokens, MFA and the pages; it asks the identity server about accounts
- communication-server -> Kotlin server that renders and sends the emails and SMS the events of the other servers call for, over Kafka
- identity-server -> Kotlin server that owns accounts, passwords, roles and groups (`docs/adr/0006`); nobody can log in without it
- management-ui -> React/TypeScript admin UI
- helm-charts -> Helm chart deployment assets
- e2e -> Playwright end-to-end tests driving management-ui against auth-server, identity-server and communication-server
- website -> Astro public project website served at https://vauthenticator.com

The glossaries are listed in `CONTEXT-MAP.md`; decisions spanning several projects live in the root `docs/adr/`.

Always use the closest AGENTS.md file. Root instructions apply only when a subtree does not have its own guide or when the work is explicitly cross-project.

Project boundaries:

- `platform`: `vauthenticator-platform-parent` (build conventions and managed versions), `vauthenticator-platform` (the shared mechanisms: Document storage, then cache, events, i18n, extensions), `vauthenticator-otel-extension` (what the OpenTelemetry agent of the servers' images does beyond its defaults, `docs/adr/0004`) and `platform-browser-telemetry` (the npm script that reports telemetry from the frontends' pages, `docs/adr/0005`); it holds mechanisms, never a server's concepts, and never imports a server. The root `pom.xml` aggregates it with `auth-server`, `communication-server` and `identity-server`, so a platform change is built and tested against the servers in the same change (`docs/adr/0001`)
- `auth-server`: login, sessions, client apps, tokens, MFA, signature keys and the pages an account holder sees, plus the local stack of every server (`auth-server/local`) and auth-server docs; it has no table, rule or admin API about accounts, and asks the identity server (`auth-server/docs/identity-server.md`)
- `communication-server`: the email and SMS templates, their admin API and Default Templates, the Welcome Resend, and the emails and SMS it sends for the authorization server's and the identity server's events (`docs/adr/0002`, `docs/adr/0003`); each contract belongs to the server that publishes the events (`auth-server/docs/authorization-server-events.md`, `identity-server/docs/identity-server-events.md`), so a change to one is a cross-project change with that server
- `identity-server`: accounts, the Password Check, locks, password lifecycle, roles and groups, and their admin API (`docs/adr/0006`). The authorization server calls its internal API, whose contract is the examples in `identity-server/src/test/resources/internal-api`, read by the tests of both: a change to it is a cross-project change with `auth-server`
- `management-ui`: standalone React admin UI, nginx local serving config, and UI docs
- `helm-charts`: Kubernetes/Helm packaging and chart documentation
- `e2e`: end-to-end test suite, its compose stack and e2e-only configuration; it builds `auth-server`, `communication-server`, `identity-server` and `management-ui` from the working tree; a fix in their sources surfaced by e2e is a cross-project change and must be called out
- `website`: static public website pages, layouts and website docs; its content describes the other projects but never changes their code

Never mix changes across projects unless explicitly requested, except for the website and changelog updates below. If a contract must change across projects, state that coupling clearly and update the related docs in the same change.

## Keeping the website and the changelog up to date

These rules apply to every project, also where a closer AGENTS.md exists.

**Website.** A story that changes what an adopter sees (features, configuration, installation, upgrade steps, architecture) updates `website/` in the same PR, following `website/AGENTS.md`. Before finishing a story, look for the pages that describe what changed and correct them. When no page needs a change, add a line to the PR description: `Website: not needed, <reason>`.

**Changelog.** Every story updates `changelog/<version>.md`, for the version in development (`0.11-SNAPSHOT` in the root `pom.xml` means `changelog/0.11.md`), in the same PR, so nothing is left to write at release time. The first story of a version creates the file, with the sections of the previous one. Add one line with the issue link under the section it belongs to, and, when an existing installation has to do something (a database migration, a changed or removed configuration key or chart value, a new required component), an entry under `## :warning: Upgrade notes`. Correct the lines an earlier story of the same version wrote when yours changes them. When there is nothing to tell a reader of the release, add a line to the PR description: `Changelog: not needed, <reason>`.

`.github/workflows/story-updates.yml` enforces both. A PR that changes `auth-server`, `communication-server`, `identity-server`, `management-ui` or `helm-charts` needs the website update or its line; one that changes any of those or `platform` needs the changelog update or its line. Documentation and tests do not count, and Dependabot PRs are skipped.

## Database access

This rule applies to every project, also where a closer AGENTS.md exists.

Code that talks to a relational database uses Spring's `JdbcClient`, with named parameters (`:name` in the SQL, `.param("name", value)`) and explicit row mapping (`.query { rs, _ -> ... }`) for rows that become domain types (a single scalar column may use `.query(Type::class.java)`); never inject `JdbcTemplate` or `NamedParameterJdbcTemplate`. `identity-server`'s `JdbcGroupRepository` is the example to follow. A framework class that accepts only `JdbcOperations` gets one built from the `DataSource` in its bean method; the project's AGENTS.md names each such exception.

## HTTP clients

This rule applies to every project, also where a closer AGENTS.md exists.

Code that calls an HTTP service uses Spring's `RestClient`, built from the injected `RestClient.Builder`, optionally behind an HTTP interface (`@HttpExchange`) backed by it; never `RestTemplate` or `WebClient`. A `RestTemplate` that a framework builds internally (the JWT decoder Spring Boot builds for `jwk-set-uri`) is not ours and stays. If we ever customise such a class and it accepts only `RestOperations`, the project's AGENTS.md names that exception.

## Release notes and generated files

Release notes live only in the root `changelog/<version>.md`, which `.github/workflows/release.yml` publishes as the GitHub release body: one file per version, covering every project, with an `## :warning: Upgrade notes` section for database migrations and changed configuration or chart values. Inner projects never get a `changelog` folder; they carry documentation only, in their README files and `docs/` folders.

Do not edit generated outputs by hand, including `auth-server/target`, `management-ui/dist`, `auth-server/dist`, `website/dist`, dependency directories, or packaged Helm chart archives.

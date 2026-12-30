# Context Map

- [Platform](platform/CONTEXT.md): the mechanisms shared by every server, such as Documents
- [Authorization Server](auth-server/CONTEXT.md): login, sessions, client apps, tokens, MFA and Pages; stores its Pages as platform Documents, asks the identity server about accounts and publishes the events of the MFA challenges
- [Identity Server](identity-server/CONTEXT.md): accounts, the Password Check, locks, password lifecycle, roles and groups; publishes the events of signups, email verifications and password resets
- [Communication Server](communication-server/CONTEXT.md): the emails and SMS it sends for the events of the authorization server and the identity server, Email and SMS Types, their templates and Default Templates; stores its templates as platform Documents
- [Management UI](management-ui/CONTEXT.md): the admin interface over the authorization server, the identity server and the communication server
- [Project Website](website/CONTEXT.md): the public website describing the other projects

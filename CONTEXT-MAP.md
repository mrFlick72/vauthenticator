# Context Map

- [Platform](platform/CONTEXT.md): the mechanisms shared by every server, such as Documents
- [Authorization Server](auth-server/CONTEXT.md): login, accounts, passwords, MFA, roles, Pages and the Tenant Setup; stores its Pages as platform Documents and publishes the events the communication server sends emails and SMS for
- [Identity Server](identity-server/CONTEXT.md): accounts, the Password Check, locks, password lifecycle, roles and groups; being built (root `docs/adr/0006`), until its cutover the authorization server still owns them all
- [Communication Server](communication-server/CONTEXT.md): the emails and SMS it sends for the authorization server's and the identity server's events, Email and SMS Types, their templates and Default Templates; stores its templates as platform Documents
- [Management UI](management-ui/CONTEXT.md): the admin interface over the authorization server
- [Project Website](website/CONTEXT.md): the public website describing the other projects

# Context Map

- [Platform](platform/CONTEXT.md): the mechanisms shared by every server, such as Documents
- [Authorization Server](auth-server/CONTEXT.md): login, accounts, passwords, MFA, roles, Pages and the Tenant Setup; stores its Pages as platform Documents and asks the communication server for emails and SMS
- [Communication Server](communication-server/CONTEXT.md): Communication Requests, Email and SMS Types, their templates and Default Templates; stores its templates as platform Documents and receives requests on its own Channel
- [Management UI](management-ui/CONTEXT.md): the admin interface over the authorization server
- [Project Website](website/CONTEXT.md): the public website describing the other projects

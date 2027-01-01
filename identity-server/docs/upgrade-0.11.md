# Upgrading an installation from 0.10 to 0.11

In 0.11 the accounts, passwords, roles and groups move from the authorization server to a new server, the identity
server, which has its own database. Without it nobody can log in. This page is the whole upgrade, in order. It is for an
existing installation: a new one runs the Tenant Setups instead (`management.md`).

Nobody can log in from step 9 to step 14. The copy itself takes a few seconds for 10,000 accounts; rehearse it on a
restored backup to know how long yours takes.

**Do not run any Tenant Setup during this upgrade**, the identity server's least of all: it would create another
Administrator, and the copy refuses a database that has rows.

The Helm commands take the releases to be named like their charts: `helm list` shows yours. Without the charts, skip the
steps marked *(charts)*.

## Before

Only two steps touch the installation: step 2 restarts the servers, so people log in again, and step 8 may change a
client application.

**1. Get the files of the release and the tools.** You need `bash`, and `psql` and `pg_dump` of the same version: 14 or
later, and not older than your PostgreSQL server. Only if you use the Redis caches, `redis-cli` too.

```bash
git clone --depth 1 --branch 0.11 https://github.com/mrFlick72/vauthenticator.git
cd vauthenticator/identity-server
```

**2. Stay on the 0.10 images** *(charts)*. The charts run the tag `latest` and pull it at every start, so any restart
could bring 0.11 before its time. This also saves your values, secrets included, for the next steps and for going back:

```bash
helm repo add vauthenticator https://mrflick72.github.io/vauthenticator && helm repo update
umask 077
for name in vauthenticator management-ui; do
  helm -n <namespace> get values "$name" -o yaml > "$name-0.10.yaml" &&
    helm -n <namespace> upgrade "$name" "vauthenticator/$name" --version 0.10 -f "$name-0.10.yaml" --set image.tag=0.10
done
```

**3. Create the database of the identity server**, empty, with a user of its own. Do not load the schema: the copy does.

```bash
createuser -h <host> -U <admin user> --pwprompt identity
createdb -h <host> -U <admin user> --owner identity identity
```

**4. Say where the two databases are.** Give the address of PostgreSQL itself, not of a pooler such as PgBouncer. For
one inside the cluster, `<host>` is `localhost` while `kubectl port-forward` runs in another terminal: see "Database" in
the README of the `identity-server` chart. Passwords go in `~/.pgpass`, not in the addresses:

```bash
touch ~/.pgpass && chmod 600 ~/.pgpass
cat >> ~/.pgpass <<'EOF'
<host>:5432:*:<user of the authorization server>:<password>
<host>:5432:*:identity:<password>
EOF

export SOURCE='postgresql://<user of the authorization server>@<host>:5432/<its database>'
export TARGET='postgresql://identity@<host>:5432/identity'
psql "$SOURCE" -c 'SELECT count(*) FROM ACCOUNT' && psql "$TARGET" -c '\conninfo'
```

**5. Check that the copy will not end up in a log.** PostgreSQL can log the statements it runs, and those of the copy
have the password hashes:

```bash
psql "$TARGET" -c "SELECT name, setting FROM pg_settings WHERE name IN
  ('log_statement', 'log_min_duration_statement', 'log_min_duration_sample', 'log_transaction_sample_rate',
   'pgaudit.log', 'auto_explain.log_min_duration')"
```

Expect `none` or `ddl` for `log_statement`, `0` for `log_transaction_sample_rate`, `none` for `pgaudit.log` and `-1` for
the others. The last two are listed only where those extensions are loaded.

With other values the copy refuses to start, unless its user is a superuser. An administrator turns each of them off for
this user only, and back with `RESET` after step 12: `ALTER ROLE identity SET log_min_duration_statement = -1`. Whatever
the settings, a statement that fails may be logged: see step 12.

**6. Prepare the new configuration**, without applying it. With the charts, write a file of values for each:
`vauthenticator-0.11.yaml` and `management-ui-0.11.yaml` start as copies of those of step 2,
`communication-server-0.11.yaml` and `identity-server-0.11.yaml` are new. The upgrade notes of the release list
everything that is new; what the accounts need is:

- **the same password algorithm**, or no copied password matches. If the authorization server has
  `password-encoder.implementation.bcrypt: false` and `password-encoder.implementation.argon2: true`, set both on the
  identity server too (chart: `application.password.encoder: argon2`). If it has neither, do nothing: it is bcrypt;
- **the values that move**, for those you have changed: password policy and history, lifecycle schedule, Failed-Login
  Lock, lifetime of the reset and verification links, Protected Roles. With the charts: "Values that moved to the
  identity-server chart" in `helm-charts/charts/README.md`. Without: `password.policy.*`,
  `password.password-history.*`, `password.password-life-cycle.cron`, `login.failed-login-lock.*`,
  `ticket.ttl.reset-password`, `ticket.ttl.email-verification`, and `vauthenticator.role.protected-from-delete`, which
  is now `identity.role.protected-from-delete`. Do not copy the names of the caches;
- **the log of the events**: if it is on, turn it on in the identity server too, for the events that move there
  (`application.events.enableLoggerConsumer`, or `event.consumer.enable.logger-event-consumer`);
- **the templates**: copy the `email/` and `sms/` folders, as they are, from the authorization server's document store to
  the communication server's own bucket or directory. This only reads the first one;
- **the browser apps**: 0.10 let a page of every client application's allowed origins call the account, role, group and
  template APIs. Now each server has a list of its own: write in both every origin that calls its APIs, not only the
  management UI's (`application.cors.allowedOrigins`, or `identity.cors.allowed-origins` and
  `communication.cors.allowed-origins`);
- **the database**: a Secret with the user and the password of step 3, and the address, in the `identity-server` chart;
- **Kafka**: with the chart's, nothing. On your own, the topics `authorization-server-events` and
  `identity-server-events`, empty or with a short retention because they are read from their start, their `-dead-letter`
  topics, and the users and rights of "Kafka" in `helm-charts/charts/README.md`;
- **the addresses**: the identity server's for the authorization server and the communication server, which the charts
  set, and its public one for the management UI (`application.identityBaseUrl`, or `IDENTITY_BASE_URL`), which has no
  default.

**7. Render the charts** *(charts)*: a value that is missing stops here and not during the outage. Four images with the
tag `0.11` are listed:

```bash
for name in vauthenticator communication-server identity-server management-ui; do
  helm -n <namespace> template "$name" "vauthenticator/$name" --version 0.11 -f "$name-0.11.yaml" --set image.tag=0.11 |
    grep 'image: .*mrflick72/'
done
```

**8. Free the scope `internal:identity`**, which 0.11 reserves: if a client application of yours has a scope with this
name, remove it now, while 0.10 still runs. Most installations have none:

```bash
psql "$SOURCE" -c "SELECT client_app_id FROM CLIENT_APPLICATION WHERE scopes LIKE '%internal:identity%'"
```

Warn the account holders: everybody logs in again, and the reset and verification links not yet used stop working.

## The upgrade

**9. Stop the authorization server**, every replica. If an identity server already runs, stop it too. First suspend what
would start it again: the automatic sync of Argo CD or Flux, and KEDA, with the first command, only if you have
`keda.enabled`. A HorizontalPodAutoscaler of your own leaves a deployment with 0 replicas alone. No pod must be listed
at the end:

```bash
kubectl -n <namespace> annotate scaledobject/vauthenticator autoscaling.keda.sh/paused-replicas="0"
kubectl -n <namespace> scale deploy/vauthenticator --replicas=0
kubectl -n <namespace> wait --for=delete pod -l app=vauthenticator --timeout=120s
sleep 60; kubectl -n <namespace> get pods -l app=vauthenticator
```

**10. Back up its database.** The file holds the password hashes: keep it where you keep your secrets.

```bash
(umask 077 && pg_dump --format=custom --file="$HOME/authorization-server-0.10.dump" "$SOURCE")
```

**11. Create and fill the new table for MFA** in the authorization server's database, from its `ACCOUNT`. The last query
must answer 0:

```bash
psql "$SOURCE" -v ON_ERROR_STOP=1 --single-transaction <<'EOF'
CREATE TABLE MFA_EMAIL_ASSOCIATION
(
    user_name varchar(255) not null,
    email     varchar(255) not null,

    primary key (user_name, email)
);

INSERT INTO MFA_EMAIL_ASSOCIATION (user_name, email)
SELECT DISTINCT a.username, a.email
FROM ACCOUNT a
         JOIN MFA_ACCOUNT_METHODS d ON d.user_name = a.username
WHERE a.email_verified
  AND d.associated::boolean
ON CONFLICT DO NOTHING;

SELECT count(*) AS missing
FROM ACCOUNT a
WHERE a.email_verified
  AND EXISTS (SELECT FROM MFA_ACCOUNT_METHODS d WHERE d.user_name = a.username AND d.associated::boolean)
  AND NOT EXISTS (SELECT FROM MFA_EMAIL_ASSOCIATION e WHERE e.user_name = a.username AND e.email = a.email);
EOF
```

**12. Copy the accounts.**

```bash
upgrade/0.11-copy-accounts.sh "$SOURCE" "$TARGET"
```

It ends with `Copied, with equal counts and checksums in the two databases` and the rows of each table. With anything
else, read the message, correct what it says and run the same command again. If it then answers that the target already
has rows, the copy was complete. The source is only read.

It warns when others are connected to a database, and goes on, because a managed PostgreSQL has sessions of its own. If
one of them was a VAuthenticator server, stop it, drop the database `identity`, create it as in step 3 and copy again.

If a row cannot be copied, PostgreSQL may write the statement that failed, with password hashes, to the log of the
target's server.

**13. Empty the old caches, only if you had turned them on** (`application.cache.account.enabled`,
`application.cache.role.enabled`; without the charts `vauthenticator.cache.account.enabled`,
`vauthenticator.cache.role.enabled`): cached accounts hold password hashes. After `for name in` write the names you had
given them (the `name` beside `enabled`): below are the chart's. After `-n` goes the Redis database. For the chart's
Redis, `kubectl -n <namespace> port-forward svc/vauthenticator-redis-master 6379:6379` runs in another terminal. Redis
goes on answering meanwhile, and no other key is touched:

```bash
redis() { redis-cli -h localhost -p 6379 -n 0 "$@"; }

for name in account_cache role_cache; do
  cursor=""
  while [ "$cursor" != 0 ]; do
    cursor=$(redis EVAL "local page = redis.call('SCAN', ARGV[1], 'MATCH', ARGV[2], 'COUNT', 1000)
      for _, key in ipairs(page[2]) do redis.call('UNLINK', key) end
      return page[1]" 0 "${cursor:-0}" "???????${name}_*")
    case "$cursor" in '' | *[!0-9]*) echo "failed: $cursor"; break ;; esac
  done
done
```

The seven `?` are needed: 0.10 writes seven bytes before the name, so `account_cache_*` finds nothing.

**14. Install 0.11.** First copy again the templates that changed after step 6. With the charts, in this order, because the
first one runs Kafka and creates the Secrets the others read; the last command only if you paused KEDA:

```bash
for name in vauthenticator communication-server identity-server management-ui; do
  helm -n <namespace> upgrade --install "$name" "vauthenticator/$name" --version 0.11 -f "$name-0.11.yaml" \
    --set image.tag=0.11 || break
done
kubectl -n <namespace> annotate scaledobject/vauthenticator autoscaling.keda.sh/paused-replicas-
```

Pass the files as above: `--reuse-values` does not work over a release of 0.10, only `--reset-then-reuse-values` does.
Without the charts: Kafka and its topics, the communication server, the identity server, the authorization server, the
management UI.

The login page is back before the identity server is: until then a login says that the service is not available, and
from then on anybody can log in. To check first, let only your own addresses through at the ingress until the end of
step 15.

Then create the client application `vauthenticator-communication-server`, which an existing tenant does not have: see
"The communication server's client app" in the upgrade notes. Until then only the resending of a welcome email fails.

**15. Check:**

- an account holder logs in with the password they had;
- a locked account is refused;
- the management UI lists the roles, and opens an account;
- the log of the identity server has no errors.

Then resume the sync of Argo CD or Flux, with the values and the tag of step 14.

## After

**16. Tell people what was not copied.** The links in the emails sent before the upgrade do not work any more:

- an account holder who was resetting the password asks for a new link from the login page;
- for an account whose email is not verified yet, an operator issues a new link with
  `PUT /api/verify-challenge` on the identity server, with the scope `admin:email-verify`;
- applications with a refresh token of 0.10 go on without a new login. The exception is an account that is in exactly
  one group: its refresh fails, as it did in 0.10, and a new login solves it.

**17. Drop the old tables**, when you are sure that you will not go back: until then the password hashes are still in
the authorization server's database too. The script stops if the table of step 11 does not exist. It cannot tell whether
it was filled: that is what the last query of step 11 is for.

```bash
psql "$SOURCE" -f upgrade/0.11-drop-old-tables.sql
```

Delete the backup of step 10, and the files of step 2, when your rules allow it.

## Going back

| When | What to do | What is lost |
| --- | --- | --- |
| up to step 13 | start 0.10 again: it ignores the new table. With the charts, B | nothing |
| from step 14 to step 16 | A, then B: its tables are as they were at step 9 | what changed on accounts since: signups, new passwords, locks, roles, groups and lifecycle rules |
| after step 17 | A, restore the backup, then B | everything since step 10, client applications, keys and MFA devices included |

**A. Stop 0.11**: pause KEDA and stop the authorization server as in step 9, then remove the new servers:

```bash
helm -n <namespace> uninstall identity-server communication-server
```

**To restore the backup**, with every server stopped:

```bash
pg_restore --clean --if-exists --single-transaction --dbname="$SOURCE" "$HOME/authorization-server-0.10.dump"
```

**B. Install 0.10** with your old values; without the charts, start the 0.10 image with its old configuration. The last
command only if you paused KEDA:

```bash
for name in vauthenticator management-ui; do
  helm -n <namespace> upgrade "$name" "vauthenticator/$name" --version 0.10 -f "$name-0.10.yaml" --set image.tag=0.10 || break
done
kubectl -n <namespace> annotate scaledobject/vauthenticator autoscaling.keda.sh/paused-replicas-
```

To upgrade again after going back, drop the database `identity` and create it as in step 3. In step 11 leave out the
`CREATE TABLE`: the table is still there, also after restoring the backup. The last query must answer 0 again.

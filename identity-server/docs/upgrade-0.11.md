# Upgrading an installation from 0.10 to 0.11

In 0.11 the accounts, passwords, roles and groups move from the authorization server to a new server, the identity
server, which has its own database. Without it nobody can log in. This page is the whole upgrade, in order. It is for an
existing installation: a new one runs the Tenant Setups instead (`management.md`).

Nobody can log in from step 5 to step 9. The copy itself takes a few seconds for 10,000 accounts; rehearse it on a
restored backup to know how long yours takes.

**Do not run any Tenant Setup during this upgrade**, the identity server's least of all: it would create another
Administrator, and the copy refuses a database that has rows.

## Before

Nothing here stops the installation.

**1. Get the files of the release and the tools.** You need `bash`, and `psql` and `pg_dump` of the same
version: 14 or later, and not older than your PostgreSQL server. Only if you use the Redis caches, `redis-cli` too.

```bash
git clone --depth 1 --branch vauthenticator-0.11 https://github.com/mrFlick72/vauthenticator.git
cd vauthenticator/identity-server
```

**2. Create the database of the identity server**, empty, with a user of its own. Do not load the schema: the copy does.

```bash
createuser -h <host> -U <admin user> --pwprompt identity
createdb -h <host> -U <admin user> --owner identity identity
```

Then tell the next commands where the two databases are. Passwords go in `~/.pgpass`, not in the addresses:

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

For a PostgreSQL inside the cluster, `<host>` is `localhost` while `kubectl port-forward` runs in another terminal: see
"Database" in the README of the `identity-server` chart.

**3. Prepare the new configuration**, without applying it. The upgrade notes of the release list everything that is new;
what the accounts need is:

- **the same password algorithm**, or no copied password matches. If the authorization server has
  `password-encoder.implementation.bcrypt: false` and `password-encoder.implementation.argon2: true`, set both on the
  identity server too (chart: `application.password.encoder: argon2`). If it has neither, do nothing: it is bcrypt;
- **the values that move**, for those you have changed: password policy and history, lifecycle schedule, Failed-Login
  Lock, lifetime of the reset and verification links, Protected Roles. With the charts: "Values that moved to the
  identity-server chart" in `helm-charts/charts/README.md`. Without: `password.policy.*`,
  `password.password-history.*`, `password.password-life-cycle.cron`, `login.failed-login-lock.*`,
  `ticket.ttl.reset-password`, `ticket.ttl.email-verification`, and `vauthenticator.role.protected-from-delete`, which
  is now `identity.role.protected-from-delete`. Do not copy the names of the caches;
- **the database**: a Secret with the user and the password of step 2, and the address, in the `identity-server` chart;
- **Kafka**: with the chart's, nothing. On your own, the topics `authorization-server-events` and
  `identity-server-events`, their `-dead-letter` topics, and the users and rights of "Kafka" in
  `helm-charts/charts/README.md`;
- **the addresses**: the identity server's for the authorization server and the communication server, which the charts
  set, and its public one for the management UI (`application.identityBaseUrl`, or `IDENTITY_BASE_URL`), which has no
  default.

**4. Free the scope `internal:identity`**, which 0.11 reserves: if a client application of yours has a scope with this
name, remove it now, while 0.10 still runs. Most installations have none:

```bash
psql "$SOURCE" -c "SELECT client_app_id FROM CLIENT_APPLICATION WHERE scopes LIKE '%internal:identity%'"
```

Warn the account holders: everybody logs in again, and the reset and verification links not yet used stop working.

## The upgrade

**5. Stop the authorization server**, every replica. If an identity server already runs, stop it too.

```bash
kubectl -n <namespace> scale deploy/vauthenticator --replicas=0
kubectl -n <namespace> wait --for=delete pod -l app=vauthenticator --timeout=120s
```

**6. Back up its database.** The file holds the password hashes: keep it where you keep your secrets.

```bash
(umask 077 && pg_dump --format=custom --file="$HOME/authorization-server-0.10.dump" "$SOURCE")
```

**7. Create the new table for MFA** in the authorization server's database. It is filled from `ACCOUNT`, so it must be done
before step 12.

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
EOF
```

**8. Copy the accounts.**

```bash
upgrade/0.11-copy-accounts.sh "$SOURCE" "$TARGET"
```

It ends with `Copied, with equal counts and checksums in the two databases` and the rows of each table. With anything
else, read the message, correct what it says and run the same command again. If it then answers that the target already
has rows, the copy was complete. The source is only read.

It warns when others are connected to a database, and goes on, because a managed PostgreSQL has sessions of its own. If
one of them was a VAuthenticator server, stop it, drop the database `identity`, create it as in step 2 and copy again.

If a row cannot be copied, PostgreSQL may write the statement that failed, with password hashes, to the log of the
target's server.

Then, **only if you had turned on the account or the role cache** (`application.cache.account.enabled`,
`application.cache.role.enabled`; without the charts `vauthenticator.cache.account.enabled`,
`vauthenticator.cache.role.enabled`), delete their keys from Redis: cached accounts hold password hashes. After `for name
in` write the names you had given them (the `name` beside `enabled`): below are the chart's. After `-n` goes the Redis
database. For the chart's Redis, `kubectl -n <namespace> port-forward svc/vauthenticator-redis-master 6379:6379` runs in
another terminal. Redis goes on answering meanwhile, and no other key is touched:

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

**9. Install 0.11**, in this order. With the charts, all in the same namespace:

1. `vauthenticator`: it runs Kafka, and creates the Secrets the others read
2. `communication-server`, after copying the templates (upgrade notes)
3. `identity-server`
4. `management-ui`

Without the charts: Kafka and its topics, the communication server, the identity server, the authorization server, the
management UI.

Then create the client application `vauthenticator-communication-server`, which an existing tenant does not have: see "The
communication server's client app" in the upgrade notes. Until then only the resending of a welcome email fails.

**10. Check**, before you let people in:

- an account holder logs in with the password they had;
- a locked account is refused;
- the management UI lists the roles, and opens an account;
- the log of the identity server has no errors.

## After

**11. Tell people what was not copied.** The links in the emails sent before the upgrade do not work any more:

- an account holder who was resetting the password asks for a new link from the login page;
- for an account whose email is not verified yet, an operator issues a new link with
  `PUT /api/verify-challenge` on the identity server, with the scope `admin:email-verify`;
- applications with a refresh token of 0.10 go on without a new login. The exception is an account that is in exactly
  one group: its refresh fails, as it did in 0.10, and a new login solves it.

**12. Drop the old tables**, when you are sure that you will not go back: until then the password hashes are still in the
authorization server's database too. It stops if step 7 was not done.

```bash
psql "$SOURCE" -f upgrade/0.11-drop-old-tables.sql
```

Delete the backup of step 6 when your rules allow it.

## Going back

| When | What to do | What is lost |
| --- | --- | --- |
| up to step 8 | start 0.10 again: it ignores the new table | nothing |
| from step 9 to step 11 | stop every 0.11 server, install 0.10 with your old values: its tables are as they were at step 5 | what changed on accounts since: signups, new passwords, locks, roles, groups and lifecycle rules |
| after step 12 | the same, after restoring the backup | everything since step 6, client applications, keys and MFA devices included |

To restore the backup, with every server stopped:

```bash
pg_restore --clean --if-exists --single-transaction --dbname="$SOURCE" "$HOME/authorization-server-0.10.dump"
```

To upgrade again after going back, drop the database `identity` and create it as in step 2. In step 7 run only the
`INSERT`: the table is still there, also after restoring the backup.

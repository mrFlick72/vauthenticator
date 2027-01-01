#!/usr/bin/env bash
# Copies the accounts of an installation that upgrades to 0.11 from the authorization server's database to the
# identity server's. See ../docs/upgrade-0.11.md, and --help.
set -euo pipefail

SCHEMA="$(CDPATH='' cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)/../src/main/resources/data/schema.sql"
COPIED="'role','groups','groups_role','account','account_role','account_group','password_history','password_lifecycle_rules'"
OWNED="$COPIED,'ticket'"

usage() {
  cat <<'HELP'
usage: 0.11-copy-accounts.sh <source-url> <target-url>

  <source-url>  the authorization server's database, of version 0.10: it is only read
  <target-url>  the identity server's database, empty or with its schema and no row. Connect as the user
                of the identity server: the tables it creates belong to this user

Copies roles, groups, accounts, password history and password lifecycle rules, and the schema when the target has
none. Everything is checked before it is committed: if anything fails, the target stays as it was.
Stop the authorization server and the identity server first.

URLs are like postgresql://user@host:5432/database. Leave the password out of them, since other users of this machine
can read a command's arguments, and give it with ~/.pgpass, a service file (postgresql:///?service=name) or
PGPASSWORD, which is used for both databases.

Connect to PostgreSQL itself, not through a pooler such as PgBouncer.
Needs psql and pg_dump, 14 or later, pg_dump not older than the source server.
Exit code: 0 when the accounts are copied, 1 when they are not, 2 for wrong arguments, 130 when stopped.
HELP
}

fail() {
  echo "$1" >&2
  exit "${2:-1}"
}

# Sets URL and PASSWORD: the password must not reach the arguments of psql and pg_dump, nor an error message
split_password() {
  local name="$1" url="$2" rest authority credentials encoded
  case "$url" in
    postgresql://* | postgres://*) ;;
    jdbc:*) fail "The $name URL is a JDBC one: write it as postgresql://user@host:5432/database" 2 ;;
    *) fail "The $name URL must start with postgresql://" 2 ;;
  esac
  rest="${url#*://}"
  authority="${rest%%/*}"
  PASSWORD=""
  URL="$url"
  if [[ "$authority" == *@* ]]; then
    credentials="${authority%%@*}"
    rest="${rest#*@}"
    URL="postgresql://${credentials%%:*}@$rest"
    if [[ "$credentials" == *:* ]]; then
      encoded="${credentials#*:}"
      [[ "$encoded" =~ ^([^%]|%[0-9A-Fa-f][0-9A-Fa-f])*$ ]] || fail "The password in the $name URL must be percent-encoded" 2
      encoded="${encoded//\\/\\\\}"
      printf -v PASSWORD '%b' "${encoded//%/\\x}"
      echo "Warning: the password in the $name URL can be read by the other users of this machine." >&2
    fi
  fi
  [[ ! "${rest%%/*}" =~ ^[^][]*:[^0-9,] ]] || fail "The $name URL has something that is not a port after the host" 2
  [[ "$rest" != *@* ]] || fail "The user and the password in the $name URL must be percent-encoded" 2
  if [[ "$rest" =~ [?\&]([^=\&]*%|password=|sslpassword=) ]]; then
    fail "Do not write a password in the parameters of the $name URL: use ~/.pgpass, a service file or PGPASSWORD" 2
  fi
}

on_source() {
  PGPASSWORD="${SOURCE_PASSWORD:-${PGPASSWORD:-}}" "$@" --no-password --dbname="$SOURCE_URL"
}

on_target() {
  PGPASSWORD="${TARGET_PASSWORD:-${PGPASSWORD:-}}" "$@" --no-password --dbname="$TARGET_URL"
}

sql=(psql --no-psqlrc --quiet --no-align --tuples-only --set=ON_ERROR_STOP=1 --set=VERBOSITY=terse)

# what both servers need to answer in the same way, whatever their version and settings
SESSION="
SELECT set_config(name, '0', false) FROM pg_settings
WHERE name IN ('statement_timeout', 'idle_in_transaction_session_timeout', 'transaction_timeout') \\g /dev/null
SET lock_timeout = '30s';
SET standard_conforming_strings = on;
SET client_encoding = 'UTF8';
SET timezone = 'UTC';
SET datestyle = 'ISO';
SET search_path = pg_catalog;"

ask_source() {
  printf '%s\n' "$SESSION" 'BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;' "$1" 'COMMIT;' | on_source "${sql[@]}"
}

# the target's questions are always rolled back: one of them creates temporary tables
ask_target() {
  printf '%s\n' "$SESSION" 'BEGIN;' "$1" 'ROLLBACK;' | on_target "${sql[@]}"
}

# one line for each column, key and constraint of the tables $2 in the schema whose oid is $1
definition_of() {
  echo "
SELECT format('%s.%s %s%s%s', c.relname, a.attname, format_type(a.atttypid, a.atttypmod),
              CASE WHEN a.attnotnull THEN ' not null' ELSE '' END, ' default ' || pg_get_expr(d.adbin, d.adrelid)) AS line
FROM pg_class c
JOIN pg_attribute a ON a.attrelid = c.oid AND a.attnum > 0 AND NOT a.attisdropped
LEFT JOIN pg_attrdef d ON d.adrelid = c.oid AND d.adnum = a.attnum
WHERE c.relnamespace = $1 AND c.relname IN ($2) AND c.relkind IN ('r', 'p')
UNION ALL
SELECT c.relname || ' ' || regexp_replace(pg_get_constraintdef(k.oid), '(public|pg_temp_[0-9]+)\\.', '', 'g')
FROM pg_constraint k JOIN pg_class c ON c.oid = k.conrelid
WHERE c.relnamespace = $1 AND c.relname IN ($2) AND k.contype IN ('p', 'u', 'f', 'c')"
}

# the kind of session is hidden from a user who may not see the others'
OTHER_SESSIONS="
SELECT format('  %s, %s: %s', usename, coalesce(nullif(application_name, ''), 'unnamed'), count(*))
FROM pg_stat_activity
WHERE datname = current_database() AND pid <> pg_backend_pid() AND usename IS NOT NULL
  AND coalesce(backend_type, 'client backend') = 'client backend'
GROUP BY usename, application_name ORDER BY 1;"

warn_about_sessions() {
  [[ -z "$2" ]] || printf 'Warning: others are connected to the %s database. If one is a VAuthenticator server, stop it and copy again into a new database:\n%s\n' "$1" "$2" >&2
}

# stops what the target's server would write of the rows to its log, as far as its user may
QUIET_LOG="
DO \$do\$
DECLARE parameter text[];
BEGIN
  FOREACH parameter SLICE 1 IN ARRAY ARRAY[['log_statement', 'none'], ['log_min_duration_statement', '-1'],
                                           ['log_min_duration_sample', '-1'], ['log_transaction_sample_rate', '0'],
                                           ['log_min_error_statement', 'panic'], ['log_min_messages', 'panic'],
                                           ['pgaudit.log', 'none'], ['auto_explain.log_min_duration', '-1']] LOOP
    CONTINUE WHEN NOT EXISTS (SELECT FROM pg_settings WHERE name = parameter[1]);
    BEGIN
      PERFORM set_config(parameter[1], parameter[2], true);
    EXCEPTION WHEN insufficient_privilege THEN NULL;
    END;
  END LOOP;
END \$do\$;"

# which of the target's tables $1 have rows
tables_with_rows() {
  local table queries=""
  for table in $1; do
    queries+="${queries:+ UNION ALL }SELECT '$table' WHERE EXISTS (SELECT FROM public.$table)"
  done
  [[ -z "$queries" ]] || ask_target "$queries;"
}

# ends the copy, for the reason $1, which is told here too: after half a statement PostgreSQL would not repeat it
raise() {
  echo "The copy stops: $1." >&2
  printf "DO \$do\$ BEGIN RAISE EXCEPTION '%s'; END \$do\$;\n" "$1"
}

dump() {
  # pg_dump 17 and later sets a parameter that older servers do not know. Only the lines before the first row are
  # touched
  on_source pg_dump --data-only --column-inserts --rows-per-insert=100 --encoding=UTF8 --lock-wait-timeout=30000 \
    --strict-names --table=public.role --table=public.groups --table=public.groups_role --table=public.account \
    --table=public.account_role --table=public.account_group --table=public.password_history \
    --table=public.password_lifecycle_rules |
    LC_ALL=C sed '1,/^INSERT INTO /{/^SET transaction_timeout = 0;$/d;}'
}

# COMMIT is the last statement and is sent only when all the others were: whatever stops before it, rolls back
copy_statements() {
  local after table
  echo "$SESSION"
  echo "BEGIN;"
  echo "$QUIET_LOG"
  if [[ -z "$TARGET_TABLES" ]]; then
    echo "SET LOCAL search_path = public;"
    cat "$SCHEMA"
  fi
  for table in role groups groups_role account account_role account_group password_history password_lifecycle_rules ticket; do
    echo "LOCK TABLE public.$table IN SHARE ROW EXCLUSIVE MODE;"
    echo "DO \$do\$ BEGIN IF EXISTS (SELECT FROM public.$table) THEN RAISE EXCEPTION 'the target has rows now'; END IF; END \$do\$;"
  done

  # an error about a row shows its code only
  echo '\set VERBOSITY sqlstate'
  if ! dump; then
    raise "the source was not read to its end"
    return 1
  fi
  echo '\set VERBOSITY terse'

  echo "SET LOCAL search_path = pg_catalog;"
  printf '%s\n' "DO \$do\$ BEGIN
  IF (SELECT string_agg(concat_ws('|', t, n, c), E'\\n' ORDER BY t COLLATE \"C\") FROM ($FINGERPRINT) f)
     IS DISTINCT FROM '$SOURCE_FINGERPRINT' THEN
    RAISE EXCEPTION 'the copy is not equal to the source';
  END IF;
END \$do\$;"

  if ! after="$(fingerprint_of_source)" || [[ "$after" != "$SOURCE_FINGERPRINT" ]]; then
    raise "the source has changed during the copy, or cannot be read any more"
    return 1
  fi
  echo "COMMIT;"
}

fingerprint_of_source() {
  ask_source "SELECT concat_ws('|', t, n, c) FROM ($FINGERPRINT) f ORDER BY t COLLATE \"C\";"
}

COPY_JOB=""
# shellcheck disable=SC2329 # called by a trap
stopped() {
  trap - INT TERM HUP
  [[ -z "$COPY_JOB" ]] || kill -TERM -- "-$COPY_JOB" 2>/dev/null || true
  fail "Stopped. Run the same command again: it refuses the target if the copy was already complete." 130
}

if [[ "${1:-}" == "--help" || "${1:-}" == "-h" ]]; then
  usage
  exit 0
fi
if [[ $# -ne 2 ]]; then
  usage >&2
  exit 2
fi

split_password source "$1"
SOURCE_URL="$URL" SOURCE_PASSWORD="$PASSWORD"
split_password target "$2"
TARGET_URL="$URL" TARGET_PASSWORD="$PASSWORD"

[[ -r "$SCHEMA" ]] || fail "The schema of the identity server is not at $SCHEMA: run this script from a checkout of the release."

for client in psql pg_dump; do
  command -v "$client" >/dev/null || fail "$client is missing: install the PostgreSQL client tools."
  version="$("$client" --version | sed 's/^[^0-9]*\([0-9]*\).*/\1/')"
  [[ "$version" -ge 14 ]] || fail "$client is version $version: 14 or later is needed."
done
PG_DUMP_VERSION="$version"

trap stopped INT TERM HUP
trap 'fail "Nothing was copied: see the error above."' ERR

# --- what the two databases are, before anything is written

IDENTITY="SELECT extract(epoch FROM pg_postmaster_start_time()) || ' ' || oid FROM pg_database WHERE datname = current_database();"

source_version="$(ask_source "SELECT current_setting('server_version_num')::int / 10000;")" ||
  fail "The source database cannot be read: see the error above. Nothing was done."
[[ "$PG_DUMP_VERSION" -ge "$source_version" ]] ||
  fail "pg_dump is version $PG_DUMP_VERSION and the source server $source_version: use a pg_dump that is not older."

target_identity="$(ask_target "$IDENTITY")" || fail "The target database cannot be read: see the error above. Nothing was done."
source_identity="$(ask_source "$IDENTITY")"
[[ "$source_identity" != "$target_identity" ]] ||
  fail "Source and target are the same database. The identity server needs a database of its own."

source_sessions="$(ask_source "$OTHER_SESSIONS")"
target_sessions="$(ask_target "$OTHER_SESSIONS")"
warn_about_sessions source "$source_sessions"
warn_about_sessions target "$target_sessions"

TARGET_TABLES="$(ask_target "SELECT c.relname FROM pg_class c WHERE c.relnamespace = 'public'::regnamespace AND c.relkind IN ('r', 'p')
  AND NOT EXISTS (SELECT FROM pg_depend d WHERE d.classid = 'pg_class'::regclass AND d.objid = c.oid AND d.deptype = 'e');")"

owned_tables="$(ask_target "SELECT relname FROM pg_class WHERE relnamespace = 'public'::regnamespace AND relkind IN ('r', 'p')
  AND relname IN ($OWNED);")"
if [[ -n "$TARGET_TABLES" && -z "$owned_tables" ]]; then
  fail "The target has tables, and none is the identity server's: give it an empty database of its own."
fi

with_rows="$(tables_with_rows "$owned_tables")"
[[ -z "$with_rows" ]] || fail "The target already has rows in: ${with_rows//$'\n'/, }
If the accounts were copied before, there is nothing to do. Otherwise drop the database, create it again and run this script again."

# the schema of this release, loaded in temporary tables, tells what the tables of both databases must look like
expected_definition() {
  ask_target "SET LOCAL search_path = pg_temp;
$(cat "$SCHEMA")
SET LOCAL search_path = pg_catalog;
$1"
}

if [[ -n "$TARGET_TABLES" ]]; then
  differences="$(expected_definition "
WITH expected AS ($(definition_of 'pg_my_temp_schema()' "$OWNED")), found AS ($(definition_of "'public'::regnamespace" "$OWNED"))
(SELECT '  missing: ' || line FROM (SELECT line FROM expected EXCEPT SELECT line FROM found) m)
UNION ALL
(SELECT '  unexpected: ' || line FROM (SELECT line FROM found EXCEPT SELECT line FROM expected) u)
ORDER BY 1;")"
  [[ -z "$differences" ]] || fail "The target does not have the schema of this release:
$differences
Drop the database, create it again and run this script again: it loads the schema."
fi

source_schemas="$(ask_source "SELECT DISTINCT n.nspname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
  WHERE c.relname = 'account' AND c.relkind IN ('r', 'p') ORDER BY 1;")"
[[ -n "$source_schemas" ]] || fail "The source has no table ACCOUNT: is it the authorization server's database?"
grep -qx public <<<"$source_schemas" || fail "The source has its tables in the schema ${source_schemas//$'\n'/, }, and this script reads the schema public only.
Restore a backup of the source in a new database, move the tables there, and copy from it:
  DROP SCHEMA public CASCADE;
  ALTER SCHEMA <schema> RENAME TO public;"

expected="$(expected_definition "SELECT line FROM ($(definition_of 'pg_my_temp_schema()' "$COPIED")) c ORDER BY line COLLATE \"C\";")"
found="$(ask_source "SELECT line FROM ($(definition_of "'public'::regnamespace" "$COPIED")) c ORDER BY line COLLATE \"C\";")"
if [[ "$expected" != "$found" ]]; then
  only_in_one() { LC_ALL=C comm "$1" <(echo "$expected") <(echo "$found"); }
  # the first word of a line is table.column, or the table for a key or constraint
  column_names() { cut -d' ' -f1 | grep -F . || true; }
  differences="$(only_in_one -23 | sed 's/^/  target: /')
$(only_in_one -13 | sed 's/^/  source: /')"
  if [[ "$(echo "$expected" | column_names)" != "$(echo "$found" | column_names)" ]]; then
    fail "The source does not have the tables of version 0.10, in the schema public. Is it the authorization server's database?
$differences"
  fi
  printf 'Warning: the tables are not defined in the same way in the two databases. The copy is checked all the same, but
it can fail, above all when the source lacks a FOREIGN KEY: add the missing ones to the source, then run this again.
%s\n' "$differences" >&2
fi

logged="$(ask_target "$QUIET_LOG
SELECT format('  %s = %s', name, setting) FROM pg_settings
WHERE (name = 'log_statement' AND setting IN ('mod', 'all'))
   OR (name = 'log_min_duration_statement' AND setting <> '-1')
   OR (name = 'log_min_duration_sample' AND setting <> '-1' AND current_setting('log_statement_sample_rate')::float > 0)
   OR (name = 'log_transaction_sample_rate' AND setting::float > 0)
   OR (name = 'pgaudit.log' AND lower(setting) <> 'none')
   OR (name = 'auto_explain.log_min_duration' AND setting <> '-1')
ORDER BY name;")"
[[ -z "$logged" ]] || fail "The target's server can write the statements of the copy to its log, which would then hold the password hashes:
$logged
This user cannot turn it off. As an administrator of the server, for the time of the copy, those of these that are listed above:
  ALTER ROLE <user> SET log_statement = 'none';
  ALTER ROLE <user> SET log_min_duration_statement = -1;
  ALTER ROLE <user> SET log_min_duration_sample = -1;
  ALTER ROLE <user> SET log_transaction_sample_rate = 0;
  ALTER ROLE <user> SET pgaudit.log = 'none';
  ALTER ROLE <user> SET auto_explain.log_min_duration = -1;
and ALTER ROLE <user> RESET <setting> afterwards."

# --- the copy

# one line for each table: its name, its rows and a checksum of all their columns, which does not depend on their order
FINGERPRINT="$(expected_definition "
SELECT string_agg(format('SELECT %L AS t, count(*) AS n, coalesce(encode(sha256(string_agg(h, ''''::bytea ORDER BY h)), ''hex''), ''empty'') AS c FROM (SELECT sha256(convert_to(ROW(%s)::text, ''UTF8'')) AS h FROM public.%I) r', relname, columns, relname), ' UNION ALL ')
FROM (
  SELECT c.relname, string_agg(quote_ident(a.attname), ', ' ORDER BY a.attname COLLATE \"C\") AS columns
  FROM pg_class c JOIN pg_attribute a ON a.attrelid = c.oid AND a.attnum > 0
  WHERE c.relnamespace = pg_my_temp_schema() AND c.relname IN ($COPIED) AND c.relkind = 'r'
  GROUP BY c.relname) t;")"

SOURCE_FINGERPRINT="$(fingerprint_of_source)" || fail "The source cannot be read: see the error above. Nothing was copied."
[[ "$SOURCE_FINGERPRINT" != *"account|0|"* ]] || fail "The source has no accounts: is it the authorization server's database?"

trap - ERR
echo "Copying the accounts."
# in a process group of its own, so that all of it can be stopped
set -m
copy_statements </dev/null | on_target "${sql[@]}" >/dev/null &
COPY_JOB="$(jobs -p %+)"
set +m
copied=true
wait "$!" || copied=false
COPY_JOB=""

# the last word is the target's own, asked again: psql also ends well when its input ends before the COMMIT
if [[ "$copied" == true ]] &&
  target_fingerprint="$(ask_target "SELECT concat_ws('|', t, n, c) FROM ($FINGERPRINT) f ORDER BY t COLLATE \"C\";")" &&
  [[ "$target_fingerprint" == "$SOURCE_FINGERPRINT" ]]; then
  echo "Copied, with equal counts and checksums in the two databases:"
  echo "$target_fingerprint" | while IFS='|' read -r table rows _; do printf '  %-26s %s\n' "$table" "$rows"; done
  owner="$(ask_target "SELECT pg_get_userbyid(relowner) FROM pg_class WHERE oid = 'public.account'::regclass;")" || owner="above"
  echo "The tables belong to the user $owner: the identity server has to connect as this user."
  exit 0
fi

echo "The copy failed: see the error above. A code alone, such as 23505, is PostgreSQL's: the message is left out because it
may show a row. The target's server may have written the statement that failed, with its rows, to its own log." >&2
if tables_now="$(ask_target "SELECT relname FROM pg_class WHERE relnamespace = 'public'::regnamespace AND relkind IN ('r', 'p') AND relname IN ($OWNED);")" &&
  [[ "$tables_now" == "$owned_tables" ]] && with_rows="$(tables_with_rows "$tables_now")" && [[ -z "$with_rows" ]]; then
  fail "The target is as it was, and the source was only read."
fi
fail "The target could not be checked. Run the same command again: it refuses the target if the copy was complete."

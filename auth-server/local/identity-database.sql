-- the identity server's own database, in the same PostgreSQL as the authorization server's (docker-compose.yml here
-- and in e2e/). The schema is mounted outside the init folder, or it would be loaded into the other database too
CREATE DATABASE identity;
\connect identity
\i /identity-server/schema.sql

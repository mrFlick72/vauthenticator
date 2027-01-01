-- Drops from the authorization server's database the tables whose rows are now the identity server's.
-- Run it by hand with psql, after the steps of ../docs/upgrade-0.11.md: from then on there is no way back to 0.10.
\set ON_ERROR_STOP on

BEGIN;

-- its rows were read from ACCOUNT: see the upgrade notes of 0.11
DO $$
BEGIN
    IF to_regclass('public.mfa_email_association') IS NULL THEN
        RAISE EXCEPTION 'The table MFA_EMAIL_ASSOCIATION is missing: create and fill it first. Nothing was dropped.';
    END IF;
END $$;

DROP TABLE public.ACCOUNT_ROLE;
DROP TABLE public.ACCOUNT_GROUP;
DROP TABLE public.GROUPS_ROLE;
DROP TABLE public.ACCOUNT;
DROP TABLE public.ROLE;
DROP TABLE public.GROUPS;
DROP TABLE public.PASSWORD_HISTORY;
DROP TABLE public.PASSWORD_LIFECYCLE_RULES;

COMMIT;

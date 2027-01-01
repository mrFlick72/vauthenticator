-- an installation of 0.10, with the values that are easy to lose in a copy; GROUPS_ROLE stays empty
INSERT INTO ROLE (name, description)
VALUES ('ROLE_USER', 'Generic user role'),
       ('VAUTHENTICATOR_ADMIN', 'it''s "the" admin'),
       ('a_role', '');
INSERT INTO GROUPS (name, description)
VALUES ('a_group', 'a group');

INSERT INTO ACCOUNT (account_non_expired, account_non_locked, credentials_non_expired, enabled, username, password, email,
                     email_verified, first_name, last_name, birth_date, phone, locale, mandatory_action, locked_until)
VALUES (true, true, true, true, 'plain@domain.com', '{hash}$of/plain\n', 'plain@domain.com', true,
        'O''Brien "Zoë" \ :name $1', E'two\nlines\tand a tab', '1980-01-31', '+39 339 2323223', 'it', 'NO_ACTION', null),
       (true, false, true, true, 'locked@domain.com', '{hash}of-locked', 'locked@domain.com', true,
        'Loked', '日本', null, null, null, 'NO_ACTION', '2026-12-30 10:11:12.123456+02'),
       (true, true, true, true, 'pending@domain.com', '{hash}of-pending', 'pending@domain.com', false,
        '', '', null, '', '', 'RESET_PASSWORD', null),
       (false, false, false, false, 'disabled@domain.com', '{hash}of-disabled', 'disabled@domain.com', false,
        'NULL', E'SET transaction_timeout = 0;\nCOMMIT;\n\\.', null, '', 'en', 'NO_ACTION', null);

INSERT INTO ACCOUNT_ROLE (account_username, role_name)
VALUES ('plain@domain.com', 'ROLE_USER'),
       ('plain@domain.com', 'ROLE_USER'), -- nothing forbids the same row twice
       ('plain@domain.com', 'VAUTHENTICATOR_ADMIN'),
       ('locked@domain.com', 'ROLE_USER');
INSERT INTO ACCOUNT_GROUP (account_username, group_name)
VALUES ('plain@domain.com', 'a_group');

INSERT INTO PASSWORD_HISTORY (user_name, created_at, password)
VALUES ('plain@domain.com', 1798812124124, '{hash}of-the-first'),
       ('plain@domain.com', 1798812124124, '{hash}of-the-second'),
       ('without-an-account@domain.com', 0, '{hash}of-a-deleted-one');
INSERT INTO PASSWORD_LIFECYCLE_RULES (user_name, evaluation_interval_seconds, created_at, last_evaluation_date, action)
VALUES ('plain@domain.com', 31536000, '2026-12-30 10:11:12.123456', null, 'PASSWORD_RESET'),
       ('locked@domain.com', 60, '2026-12-30 10:11:12', '2026-12-30 10:12:12.5', 'ACCOUNT_LOCK');

INSERT INTO TICKET (ticket, ttl, user_name, client_application_id)
VALUES ('a-ticket', 1, 'plain@domain.com', 'a-client-app');

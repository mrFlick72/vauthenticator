CREATE TABLE ROLE
(
    name        varchar(64)  not null PRIMARY KEY,
    description varchar(255) not null DEFAULT ''
);

CREATE TABLE GROUPS
(
    name        varchar(64)  not null PRIMARY KEY,
    description varchar(255) not null DEFAULT ''
);


CREATE TABLE GROUPS_ROLE
(
    group_name varchar(64) not null,
    role_name  varchar(64) not null,

    FOREIGN KEY (group_name) REFERENCES GROUPS (name) on delete cascade,
    FOREIGN KEY (role_name) REFERENCES ROLE (name) on delete cascade,

    primary key (group_name, role_name)
);

CREATE TABLE ACCOUNT
(
    account_non_expired     boolean      not null default false,
    account_non_locked      boolean      not null default false,
    credentials_non_expired boolean      not null default false,
    enabled                 boolean      not null default false,

    username                varchar(255) not null primary key,
    password                varchar(255) not null,

    email                   varchar(255) not null unique,
    email_verified          boolean      not null default false,

    first_name              varchar(255) not null default '',
    last_name               varchar(255) not null default '',

    birth_date              date,
    phone                   varchar(30)           default '',
    locale                  varchar(10)           default 'en',
    mandatory_action        varchar(100) not null default 'NO_ACTION',
    locked_until            TIMESTAMP WITH TIME ZONE
);

CREATE TABLE ACCOUNT_ROLE
(
    account_username varchar(255) not null,
    role_name        varchar(64)  not null,


    FOREIGN KEY (account_username) REFERENCES ACCOUNT (username) on delete cascade,
    FOREIGN KEY (role_name) REFERENCES ROLE (name) on delete cascade
);

CREATE TABLE ACCOUNT_GROUP
(
    account_username varchar(255) not null,
    group_name       varchar(64)  not null,


    FOREIGN KEY (account_username) REFERENCES ACCOUNT (username) on delete cascade,
    FOREIGN KEY (group_name) REFERENCES GROUPS (name) on delete cascade
);

CREATE TABLE PASSWORD_HISTORY
(
    user_name  varchar(255) not null,
    created_at bigint       not null default 0,
    password   varchar(255) not null,

    primary key (user_name, password)
);

CREATE TABLE TICKET
(
    ticket                varchar(255) not null primary key,
    ttl                   bigint       not null default 0,
    user_name             varchar(255) not null,
    client_application_id varchar(255) not null,
    purpose               varchar(32)  not null
);

CREATE TABLE PASSWORD_LIFECYCLE_RULES
(
    user_name            varchar(255) not null,
    evaluation_interval_seconds bigint not null,
    created_at           TIMESTAMP    not null,
    last_evaluation_date TIMESTAMP,
    action               varchar(255) not null,
    primary key (user_name, action)
);

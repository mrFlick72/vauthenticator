# MFA sequence diagrams

The MFA use cases from the HTTP entry point down to the stores. The endpoints are described in [mfa.md](mfa.md), the vocabulary (MFA Device, Enrolled, Associated, Default Device, Revoke) in [CONTEXT.md](../CONTEXT.md).

Every adapter appears only as the port it implements (`«interface»`): the JDBC repositories, the KMS and plain-Java key components, and the email and SMS senders are interchangeable behind them (see [profiles.md](profiles.md)). Domain classes appear by name. Stores are marked `(database)`.

Accounts are the identity server's: `AccountHolders` asks it at most once per HTTP request for the same account, so a later `find` in a diagram is answered from memory. When it does not answer, the request ends with `503` ([identity-server.md](identity-server.md)).

The diagrams are Mermaid, so GitHub renders them in place.

## 1. Enrol an MFA Device

`POST /api/mfa/enrollment`: registers a channel as an enrolled device, sends it a code and returns the ticket to associate it with.

```mermaid
sequenceDiagram
    actor Client
    participant EP as MfaEnrolmentAssociationEndPoint
    participant PV as PermissionValidator
    participant Enrollment as MfaMethodsEnrollment
    participant Accounts as «interface»<br/>AccountHolders
    participant MfaRepo as «interface»<br/>MfaAccountMethodsRepository
    participant KeyRepository
    participant KeyGenerator as «interface»<br/>KeyGenerator
    participant KeyStorage as «interface»<br/>KeyStorage
    participant Issue as IssueMfaChallenge
    participant TicketCreator
    participant TicketRepo as «interface»<br/>TicketRepository
    participant Identity as Identity server<br/>(HTTP)
    participant MfaDB as MFA device store<br/>(database)
    participant KeyDB as Key store<br/>(database)
    participant TicketDB as Ticket store<br/>(database)
    Client->>EP: POST /api/mfa/enrollment<br/>{mfaMethod, mfaChannel}<br/>Bearer JWT
    EP->>PV: validate(authentication, mfa:enrollment)
    Note right of PV: JWT only (ADR 0007):<br/>no JWT → 401, missing scope → 403
    EP->>Enrollment: enroll(userName, mfaMethod, mfaChannel, clientAppId)
    Enrollment->>Accounts: find(userName)
    Accounts->>Identity: POST /internal/account-lookup
    Note right of Enrollment: associates the account's verified email:<br/>see 8. Associate the verified email
    Enrollment->>MfaRepo: findBy(userName, mfaMethod, mfaChannel)
    MfaRepo->>MfaDB: read device
    opt channel not registered yet
        Enrollment->>MfaRepo: save(userName, mfaMethod, mfaChannel, associated = false)
        MfaRepo->>KeyRepository: createKeyFrom(masterKid, SYMMETRIC, MFA)
        KeyRepository->>KeyGenerator: dataKeyFor(masterKid)
        KeyRepository->>KeyStorage: store(masterKid, kid, dataKey, SYMMETRIC, MFA)
        KeyStorage->>KeyDB: write key
        MfaRepo->>MfaDB: write device (new mfaDeviceId, key id)
    end
    alt device already associated
        Enrollment-->>EP: MfaAssociationFailureException(ALREADY_ASSOCIATED)
        EP-->>Client: 409 Conflict {reason}
    end
    Enrollment->>TicketRepo: deleteMfaEnrollmentTicketsFor(userName, mfaDeviceId)
    TicketRepo->>TicketDB: delete the device's pending enrollment tickets
    Note right of TicketRepo: the latest enrollment replaces the earlier ones (ADR 0013)
    Enrollment->>Issue: issueFor(userName, mfaDeviceId)
    Note right of Issue: see 6. Issue a challenge
    Enrollment->>TicketCreator: createTicketFor(account, clientAppId,<br/>mfa context: mfaDeviceId, mfaMethod, mfaChannel,<br/>purpose = mfaEnrollment)
    Note right of TicketCreator: lifetime: ticket.ttl.mfa-enrollment (ADR 0014)
    TicketCreator->>TicketRepo: store(ticket)
    TicketRepo->>TicketDB: write ticket
    EP-->>Client: 201 Created {ticket}
```

## 2. Associate an MFA Device

`POST /api/mfa/associate`: confirms the code sent to an enrolled device and makes it associated. Every failure is an `MfaAssociationFailureException` whose reason the endpoint maps to a status and a `{reason}` body: `WRONG_CODE` → `422`, `INVALID_TICKET` → `410`, `ALREADY_ASSOCIATED` → `409` (ADR 0013). The email-verification link has nothing to do with it: it only verifies the account's email, which is associated as in 8.

```mermaid
sequenceDiagram
    actor Client
    participant EP as MfaEnrolmentAssociationEndPoint
    participant PV as PermissionValidator
    participant Association as MfaMethodsEnrollmentAssociation
    participant TicketRepo as «interface»<br/>TicketRepository
    participant MfaRepo as «interface»<br/>MfaAccountMethodsRepository
    participant Verifier as OtpMfaVerifier
    participant Accounts as «interface»<br/>AccountHolders
    participant OtpMfa as «interface»<br/>OtpMfa
    participant TicketDB as Ticket store<br/>(database)
    participant Identity as Identity server<br/>(HTTP)
    participant MfaDB as MFA device store<br/>(database)
    Client->>EP: POST /api/mfa/associate<br/>{ticket, code}<br/>Bearer JWT
    EP->>PV: validate(authentication, mfa:enrollment)
    EP->>Association: associate(userName, ticket, code)
    Association->>TicketRepo: loadFor(ticketId)
    TicketRepo->>TicketDB: read ticket, if not expired
    alt expired, unknown, another account's, or not purpose = mfaEnrollment
        Association-->>EP: INVALID_TICKET (the ticket is left in place)
    end
    Association->>Accounts: find(userName)
    Accounts->>Identity: POST /internal/account-lookup
    Note right of Association: associates the account's verified email:<br/>see 8. Associate the verified email
    Association->>MfaRepo: findBy(userName, mfaMethod, mfaChannel) from the ticket
    MfaRepo->>MfaDB: read device
    alt device gone, or not the device the ticket names
        Association->>TicketRepo: delete(ticketId)
        Association-->>EP: INVALID_TICKET
    else device already associated
        Association->>TicketRepo: delete(ticketId)
        Association-->>EP: ALREADY_ASSOCIATED
    end
    Association->>TicketRepo: recordCodeAttempt(ticketId)
    TicketRepo->>TicketDB: code_attempts + 1, returned (one UPDATE ... RETURNING)
    alt ticket consumed meanwhile
        Association-->>EP: INVALID_TICKET
    else more than five codes
        Association->>TicketRepo: delete(ticketId)
        Association-->>EP: INVALID_TICKET
    end
    Association->>Verifier: verifyMfaChallengeToBeAssociatedFor(userName, mfaDeviceId, code)
    Verifier->>MfaRepo: findBy(mfaDeviceId)
    Note right of Verifier: missing or another account's device<br/>→ MfaDeviceNotFoundException
    Verifier->>Accounts: find(userName)
    Note right of Accounts: asked already in this request
    Verifier->>OtpMfa: verify(account, mfaMethod, mfaChannel, code)
    Note right of OtpMfa: secret lookup: see 6. Issue a challenge
    alt wrong code (WrongMfaCodeException), below the fifth
        Association-->>EP: WRONG_CODE (the ticket is kept, so the code can be retried)
    else fifth wrong code
        Association->>TicketRepo: delete(ticketId)
        Association-->>EP: INVALID_TICKET
    else device not found, or any other MfaException
        Association->>TicketRepo: delete(ticketId)
        Association-->>EP: INVALID_TICKET
    end
    Association->>MfaRepo: save(userName, mfaMethod, mfaChannel, associated = true)
    MfaRepo->>MfaDB: write device (same id and key)
    Association->>MfaRepo: getDefaultDevice(userName)
    opt account has no default device
        Association->>MfaRepo: setAsDefault(userName, mfaDeviceId)
        MfaRepo->>MfaDB: write default
    end
    Association->>TicketRepo: delete(ticketId)
    TicketRepo->>TicketDB: delete ticket
    EP-->>Client: 204 No Content
```

## 3. List the MFA Devices

`GET /api/mfa/enrollment[?associated=true|false|all]`: also called by the login MFA page through the browser session, without the parameter (associated devices only).

```mermaid
sequenceDiagram
    actor Client as Client or login MFA page
    participant EP as MfaEnrolmentAssociationEndPoint
    participant PV as PermissionValidator
    participant ClientAppRepo as «interface»<br/>ClientApplicationRepository
    participant Enrollment as MfaMethodsEnrollment
    participant MfaRepo as «interface»<br/>MfaAccountMethodsRepository
    participant Accounts as «interface»<br/>AccountHolders
    participant Masker as SensitiveDataMaskerResolver
    participant ClientAppDB as Client application store<br/>(database)
    participant Identity as Identity server<br/>(HTTP)
    participant MfaDB as MFA device store<br/>(database)
    Client->>EP: GET /api/mfa/enrollment<br/>Bearer JWT or browser session
    EP->>PV: validate(authentication, session, mfa:enrollment)
    alt bearer JWT
        PV->>PV: check the token scopes
    else browser session
        PV->>ClientAppRepo: findOne(session client app id)
        ClientAppRepo->>ClientAppDB: read client application
        Note right of PV: no resolvable client app → 403 (ADR 0008)
    end
    alt associated not true, false or all
        EP-->>Client: 400 Bad Request
    end
    EP->>Enrollment: getEnrollmentsFor(userName, association filter, masked = true)
    Enrollment->>Accounts: find(userName)
    Accounts->>Identity: POST /internal/account-lookup
    Note right of Enrollment: associates the account's verified email:<br/>see 8. Associate the verified email
    Enrollment->>MfaRepo: getDefaultDevice(userName)
    MfaRepo->>MfaDB: read default
    Enrollment->>MfaRepo: findAll(userName)
    MfaRepo->>MfaDB: read the account's devices
    Note right of Enrollment: keeps the devices the filter accepts<br/>(default: associated only)
    Enrollment->>Masker: mask userName and channel per mfaMethod
    EP-->>Client: 200 OK [devices, default and associated flagged]
```

## 4. Set the Default Device

`PUT /api/mfa/device`.

```mermaid
sequenceDiagram
    actor Client
    participant EP as MfaEnrolmentAssociationEndPoint
    participant PV as PermissionValidator
    participant MfaDevices
    participant MfaRepo as «interface»<br/>MfaAccountMethodsRepository
    participant MfaDB as MFA device store<br/>(database)
    Client->>EP: PUT /api/mfa/device {mfaDeviceId}<br/>Bearer JWT
    EP->>PV: validate(authentication, mfa:enrollment)
    EP->>MfaDevices: setAsDefault(userName, mfaDeviceId)
    Note right of MfaDevices: associates the account's verified email:<br/>see 8. Associate the verified email
    MfaDevices->>MfaRepo: findBy(mfaDeviceId)
    MfaRepo->>MfaDB: read device
    alt missing, another account's, or only enrolled
        MfaDevices-->>EP: MfaDeviceNotFoundException
        EP-->>Client: 404 Not Found
    end
    MfaDevices->>MfaRepo: setAsDefault(userName, mfaDeviceId)
    MfaRepo->>MfaDB: write default
    EP-->>Client: 204 No Content
```

## 5. Revoke an MFA Device

`DELETE /api/mfa/enrollment/{mfaDeviceId}`: the rules are in ADR 0009. The repository runs the domain's check between reading and deleting, so an adapter that can (JDBC) holds the account's devices locked for the whole step.

```mermaid
sequenceDiagram
    actor Client
    participant EP as MfaEnrolmentAssociationEndPoint
    participant PV as PermissionValidator
    participant MfaDevices
    participant MfaRepo as «interface»<br/>MfaAccountMethodsRepository
    participant KeyRepository
    participant KeyStorage as «interface»<br/>KeyStorage
    participant Events as EventsDispatcher
    participant MfaDB as MFA device store<br/>(database)
    participant KeyDB as Key store<br/>(database)
    Client->>EP: DELETE /api/mfa/enrollment/{mfaDeviceId}<br/>Bearer JWT
    EP->>PV: validate(authentication, mfa:enrollment)
    EP->>MfaDevices: revoke(userName, mfaDeviceId, clientAppId)
    Note right of MfaDevices: associates the account's verified email:<br/>see 8. Associate the verified email
    MfaDevices->>MfaRepo: revoke(userName, mfaDeviceId, check)
    MfaRepo->>MfaDB: read the account's devices and default<br/>(JDBC: SELECT … FOR UPDATE)
    alt no device of the account with this id
        MfaRepo-->>MfaDevices: MfaDeviceNotFoundException
        EP-->>Client: 404 Not Found
    end
    MfaRepo->>MfaDevices: check(candidate: device, accountDevices, defaultDevice)
    alt the account's last associated device
        MfaDevices-->>EP: MfaDeviceRevocationException(LAST_ASSOCIATED_DEVICE)
        EP-->>Client: 409 Conflict {reason}
    else the Default Device
        MfaDevices-->>EP: MfaDeviceRevocationException(DEFAULT_DEVICE)
        EP-->>Client: 409 Conflict {reason}
    end
    MfaRepo->>MfaDB: delete device
    MfaRepo-->>MfaDevices: revoked device
    MfaDevices->>KeyRepository: deleteKeyFor(device key, MFA)
    KeyRepository->>KeyStorage: justDeleteKey(kid, MFA)
    KeyStorage->>KeyDB: delete key
    Note right of MfaDevices: a failed key delete is logged,<br/>the device is already gone
    MfaDevices->>Events: dispatch(MfaDeviceRevokedEvent(mfaDeviceId, mfaMethod))
    EP-->>Client: 204 No Content
```

## 6. Issue a challenge

`PUT /api/mfa/challenge` (API, optional `mfa-device-id`) and `GET /mfa-challenge/send` (login MFA page, Default Device). Enrolment (1) issues one the same way for the new device.

```mermaid
sequenceDiagram
    actor Client as Client or login MFA page
    participant EP as MfaChallengeEndPoint /<br/>MfaController
    participant PV as PermissionValidator
    participant Issue as IssueMfaChallenge
    participant MfaRepo as «interface»<br/>MfaAccountMethodsRepository
    participant Accounts as «interface»<br/>AccountHolders
    participant OtpMfa as «interface»<br/>OtpMfa
    participant KeyRepository
    participant KeyStorage as «interface»<br/>KeyStorage
    participant KeyDecrypter as «interface»<br/>KeyDecrypter
    participant Events as «interface»<br/>EventsDispatcher
    participant Identity as Identity server<br/>(HTTP)
    participant MfaDB as MFA device store<br/>(database)
    participant KeyDB as Key store<br/>(database)
    Client->>EP: PUT /api/mfa/challenge[?mfa-device-id]<br/>or GET /mfa-challenge/send
    opt PUT /api/mfa/challenge
        EP->>PV: validate(authentication, session, mfa:always)
    end
    EP->>Issue: issueFor(userName[, mfaDeviceId])
    Issue->>Accounts: find(userName)
    Accounts->>Identity: POST /internal/account-lookup
    Note right of Issue: associates the account's verified email:<br/>see 8. Associate the verified email
    alt mfa-device-id given
        Issue->>MfaRepo: findBy(mfaDeviceId)
        MfaRepo->>MfaDB: read device
    else Default Device
        Issue->>MfaRepo: getDefaultDevice(userName)
        MfaRepo->>MfaDB: read default
        Note right of Issue: no default device → no challenge is issued
        Issue->>MfaRepo: findBy(defaultDeviceId)
    end
    Issue->>OtpMfa: generateSecretKeyFor(account, mfaMethod, mfaChannel)
    OtpMfa->>MfaRepo: findBy(account email, mfaMethod, mfaChannel)
    Note right of OtpMfa: no such device on the account → MfaException
    OtpMfa->>KeyRepository: keyFor(device key, MFA)
    KeyRepository->>KeyStorage: findOne(kid, MFA)
    KeyStorage->>KeyDB: read key
    OtpMfa->>KeyDecrypter: decryptKey(encrypted data key)
    Issue->>OtpMfa: getTOTPCode(secret)
    Issue->>Events: dispatch(MfaChallengeIssuedEvent: account, mfaMethod, mfaChannel, mfaCode, validUntil)
    Note right of Events: published as MfaChallengeIssued on Kafka, the code in its secret part,<br/>the communication server sends it by email or SMS, as mfaMethod says, later
    EP-->>Client: 200 OK, or redirect to /mfa-challenge
```

## 7. Verify the second factor at login

`POST /mfa-challenge`: the login MFA page submits the code, optionally with the device it was sent to. Verification fails closed when the device cannot be resolved (VA-SEC-19). Passing it makes MFA a passed step for the rest of the session, then resumes the authorization request that asked for it; the login workflow is checked again on every authorization request (see [login-workflow.md](login-workflow.md) and ADR 0010).

```mermaid
sequenceDiagram
    actor Browser as Login MFA page
    participant Controller as MfaController
    participant Verifier as OtpMfaVerifier
    participant MfaRepo as «interface»<br/>MfaAccountMethodsRepository
    participant Accounts as «interface»<br/>AccountHolders
    participant OtpMfa as «interface»<br/>OtpMfa
    participant Publisher as «interface»<br/>ApplicationEventPublisher
    participant Handlers as «interface»<br/>AuthenticationSuccessHandler /<br/>AuthenticationFailureHandler
    participant Identity as Identity server<br/>(HTTP)
    participant MfaDB as MFA device store<br/>(database)
    Browser->>Controller: POST /mfa-challenge<br/>mfa-code[, mfa-device-id]<br/>browser session
    Controller->>Verifier: verifyAssociatedMfaChallengeFor(userName[, mfaDeviceId], code)
    Verifier->>Accounts: find(userName)
    Accounts->>Identity: POST /internal/account-lookup
    Note right of Verifier: associates the account's verified email:<br/>see 8. Associate the verified email
    opt no mfa-device-id: Default Device
        Verifier->>MfaRepo: getDefaultDevice(userName)
        MfaRepo->>MfaDB: read default
        Note right of Verifier: no default device → MfaDeviceNotFoundException
    end
    Verifier->>MfaRepo: findBy(mfaDeviceId)
    MfaRepo->>MfaDB: read device
    Note right of Verifier: missing or another account's device → MfaDeviceNotFoundException<br/>only enrolled → UnAssociatedMfaVerificationException
    Verifier->>OtpMfa: verify(account, mfaMethod, mfaChannel, code)
    Note right of OtpMfa: secret lookup: see 6. Issue a challenge,<br/>wrong code → MfaException
    alt verified
        Controller->>Publisher: publishEvent(MfaSuccessEvent)
        Controller->>Handlers: onAuthenticationSuccess → MFA step passed in the session,<br/>resume the saved authorization request
    else any exception
        Controller->>Publisher: publishEvent(MfaFailureEvent)
        Controller->>Handlers: onAuthenticationFailure
    end
```

## 8. Associate the verified email

Every use case above calls it before it reads the account's devices. It happens once per account and email, so a device the account holder revoked does not come back (ADR 0009). The row and the device are written in one transaction: a request that arrives meanwhile waits for it, then finds the device.

```mermaid
sequenceDiagram
    participant UseCase as Any MFA use case
    participant Associate as AssociateVerifiedEmail
    participant Once as «interface»<br/>EmailAssociationRepository
    participant MfaRepo as «interface»<br/>MfaAccountMethodsRepository
    participant MfaDB as MFA device store<br/>(database)
    UseCase->>Associate: execute(account)
    opt the account's email is verified
        Associate->>Once: once(userName, email, association)
        Once->>MfaDB: insert (userName, email) in MFA_EMAIL_ASSOCIATION, on conflict do nothing
        opt row inserted
            Once->>Associate: association()
            Associate->>MfaRepo: findAll(userName)
            opt no associated device on the email
                Associate->>MfaRepo: save(userName, EMAIL_MFA_METHOD, email, associated = true)
                Note right of MfaRepo: a device only enrolled keeps its id and key
            end
            opt account has no default device
                Associate->>MfaRepo: setAsDefault(userName, mfaDeviceId)
            end
        end
    end
```

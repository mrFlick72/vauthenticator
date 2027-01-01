---
layout: ../../layouts/DocsLayout.astro
title: Multi-factor authentication
description: Add another verification step to the sign-in experience.
section: Features · Authentication
---

## What it provides

VAuthenticator includes MFA with one-time codes sent by email or SMS. The login workflow integrates MFA challenges, while enrollment APIs support registering and associating devices.

An MFA device is one method (email or SMS) on one channel: an email address or a phone number. A device is enrolled when it is registered, and associated once the account holder confirms the code sent to it. Only associated devices count as a second factor. One associated device is the default device, which receives the login challenge unless the sign-in page picks another one. The account's verified email needs no code: it is associated the first time the account's devices are used, for instance at the first sign-in that asks for MFA, and it is the default device unless the account holder already has one. An email the account holder revokes does not come back by itself.

The text of a challenge is a template an administrator can edit, for email and for SMS alike, from the management UI or the template APIs. The communication server keeps the templates and sends the codes; its tenant setup saves default templates on a new installation. The authorization server only publishes that a code was issued and does not learn whether it was delivered, so a missing template or a refused phone number shows no error at sign-in: the code does not arrive.

## When it is useful

Use MFA when a password alone is insufficient for the sign-in experience your application needs. A client application requires it with the `mfa:always` scope. The available channel depends on how the communication server is configured: SMTP for email, AWS SNS for SMS.

## How MFA applies at sign-in

A client application with the `mfa:always` scope gets a sign-in only once the account holder has passed the MFA challenge. The check runs every time an application asks for a sign-in, so leaving the MFA page does not skip it. A challenge passed once counts for every application that requires MFA for the rest of the session, and signing in again with the password starts over.

A client application with `mfa:always` must also have the `mfa:enrollment` scope. The MFA sign-in page lists the account's devices on behalf of that application, so without `mfa:enrollment` it cannot find a device and every code is rejected as wrong or expired.

## Managing MFA devices

Your application can let account holders manage their own devices through the API, with a bearer token carrying the `mfa:enrollment` scope:

- enroll a new email address or phone number, and associate it with the code it receives
- list the account's devices, with the email addresses and phone numbers masked: by default only the associated ones, or on request the enrollments still waiting for their code, or both
- choose the default device
- revoke a device they no longer use

An enrollment is confirmed with the code sent to the device, within five minutes by default. At most five codes are checked against one enrollment; after that, or once it expires, the account holder enrolls the device again. Enrolling a channel again replaces its earlier pending enrollment, so only the latest code works. A channel whose device is already associated cannot be enrolled again.

A failed association says why, so your application can react without guessing: the code is wrong (ask for it again), the enrollment is no longer valid (enroll again), or the device is already associated (refresh the device list). The reason is in the response body, `WRONG_CODE`, `INVALID_TICKET` or `ALREADY_ASSOCIATED`, with `422`, `410` and `409` as the status.

Existing PostgreSQL databases need a new column and, from 0.11, a new table before upgrading; the API reference below gives the first statement and the [0.11 release notes](https://github.com/mrFlick72/vauthenticator/blob/main/changelog/0.11.md) the others.

Revocation always leaves the account with a usable second factor. The account's last associated device cannot be revoked, and the default device can be revoked only after another device has been made the default. A revoked device and its key are deleted; enrolling the same channel again creates a new device.

The login check fails closed. If the device cannot be found, belongs to another account, or the account has no default device, the second factor is rejected rather than skipped.

## A concrete example

For an email channel, an account enrolls the destination, receives a verification code, and confirms the association. During login, a challenge is sent to the enrolled channel for verification.

To replace that email with a phone, the account enrolls and associates the phone, makes it the default device, and then revokes the email device. Trying to revoke the email while it is still the default is refused with `409 Conflict` and the reason `DEFAULT_DEVICE`.

[Read the MFA API reference, including a revocation walkthrough](https://github.com/mrFlick72/vauthenticator/blob/main/auth-server/docs/mfa.md).

[See the sequence diagrams of each MFA use case](https://github.com/mrFlick72/vauthenticator/blob/main/auth-server/docs/mfa-sequence-diagrams.md).

[Read how the login workflow runs MFA and the mandatory password change](https://github.com/mrFlick72/vauthenticator/blob/main/auth-server/docs/login-workflow.md).

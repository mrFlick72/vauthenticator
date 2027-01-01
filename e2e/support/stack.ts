import {expect} from '@playwright/test';
import {execFileSync} from 'node:child_process';
import {join} from 'node:path';
import {uniqueId} from './unique';

const COMPOSE_FILE = join(__dirname, '..', 'docker-compose.yml');

function compose(args: string[], input?: string) {
    return execFileSync('docker', ['compose', '-f', COMPOSE_FILE, ...args], {encoding: 'utf8', maxBuffer: 256 * 1024 * 1024, input});
}

export function serverLogs(since: Date) {
    return compose(['logs', '--no-color', '--no-log-prefix', '--since', since.toISOString(), 'auth-server', 'communication-server', 'identity-server']);
}

export function stopIdentityServer() {
    compose(['stop', 'identity-server']);
}

/** Starts it again and waits until it answers; it does nothing when the server is running. */
export async function startIdentityServer() {
    compose(['start', 'identity-server']);
    await expect.poll(() => fetch('http://localhost:9098/actuator/health').then(({ok}) => ok, () => false), {timeout: 90_000}).toBe(true);
}

/** The first link with this path in the newest email to this address that has one, or `undefined` when none has yet. */
export function linkEmailedTo(email: string, path: string): string | undefined {
    const link = new RegExp(`https?://[^"'\\s<>]*${path}[^"'\\s<>]+`);
    // signing up sends two emails in no given order: the link is not necessarily in the last one
    return emailsTo(email).map(({body}) => link.exec(body)?.[0]).find(Boolean);
}

/** The code in the newest MFA email to this address, or `undefined` when there is none yet. */
export function mfaCodeEmailedTo(email: string): string | undefined {
    // told apart by its subject, and read as the only six digits: the template scenarios rewrite the MFA body meanwhile
    const mfaEmail = emailsTo(email).find(({subject}) => subject === 'mfa code');
    return mfaEmail && /\b\d{6}\b/.exec(mfaEmail.body)?.[0];
}

type Email = {subject: string, body: string};

// newest first, as mailhog returns them
function emailsTo(address: string): Email[] {
    // asked from inside its container: the stack does not publish mailhog's port
    const found = compose(['exec', '-T', 'mail-server', 'wget', '-qO-',
        `http://localhost:8025/api/v2/search?kind=to&query=${encodeURIComponent(address)}`]);
    return JSON.parse(found).items.map(({Content}: {Content: {Headers: {Subject: string[]}, Body: string}}) => ({
        subject: Content.Headers.Subject[0],
        body: Content.Body.replace(/=\r?\n/g, '').replace(/=3D/g, '='),
    }));
}

/** Puts the account in a new group, written straight to the identity server's database since no api does it (#525), and returns its name. */
export function putInGroup(email: string) {
    const group = uniqueId();
    // psql quotes the variables itself (:'name'), which it does for what it reads from stdin, not for -c
    compose(['exec', '-T', 'postgres', 'psql', '-U', 'postgres', '-d', 'identity', '-v', 'ON_ERROR_STOP=1', '-v', `email=${email}`, '-v', `group=${group}`],
        `INSERT INTO GROUPS (name) VALUES (:'group');
         INSERT INTO ACCOUNT_GROUP (account_username, group_name) VALUES (:'email', :'group');`);
    return group;
}

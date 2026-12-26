import {execFileSync} from 'node:child_process';
import {join} from 'node:path';

const COMPOSE_FILE = join(__dirname, '..', 'docker-compose.yml');

function compose(...args: string[]) {
    return execFileSync('docker', ['compose', '-f', COMPOSE_FILE, ...args], {encoding: 'utf8', maxBuffer: 256 * 1024 * 1024});
}

export function serverLogs(since: Date) {
    return compose('logs', '--no-color', '--no-log-prefix', '--since', since.toISOString(), 'auth-server', 'communication-server');
}

/** The first link in the last email mailhog received for this address, or `undefined` when there is none yet. */
export function linkEmailedTo(email: string, path: string): string | undefined {
    // asked from inside its container: the stack does not publish mailhog's port
    const found = compose('exec', '-T', 'mail-server', 'wget', '-qO-',
        `http://localhost:8025/api/v2/search?kind=to&query=${encodeURIComponent(email)}`);
    const [last] = JSON.parse(found).items;
    const body = last?.Content.Body.replace(/=\r?\n/g, '').replace(/=3D/g, '=') ?? '';
    return new RegExp(`https?://[^"'\\s<>]*${path}[^"'\\s<>]+`).exec(body)?.[0];
}

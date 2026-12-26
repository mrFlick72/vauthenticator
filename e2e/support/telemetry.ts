import {createServer} from 'node:http';

/** The port of the collector in e2e/auth-server/application.yml and e2e/management-ui.env. */
const COLLECTOR_PORT = 4398;

export interface SentSpan {
    name: string;
    attributes: Record<string, unknown>;
}

/**
 * Listens as the collector and keeps what the pages send; `raw` is every body as it was sent, to look for what must not
 * be there. A real server, since playwright cannot intercept what a page sends while it is being left. Every page of
 * the run reports here, so only the `telemetry` project, which runs alone, may use it.
 */
export async function startCollector() {
    const raw: string[] = [];
    const server = createServer((request, response) => {
        let body = '';
        request.on('data', chunk => body += chunk);
        request.on('end', () => {
            if (request.method === 'POST') {
                raw.push(body);
            }
            response.writeHead(200, {'access-control-allow-origin': '*', 'access-control-allow-headers': 'content-type'}).end('{}');
        });
    });
    await new Promise<void>((resolve, reject) => server.once('error', reject).listen(COLLECTOR_PORT, resolve));

    const spans = (): SentSpan[] => raw.flatMap(body => JSON.parse(body).resourceSpans)
        .flatMap(resource => resource.scopeSpans)
        .flatMap(scope => scope.spans)
        .map(({name, attributes}) => ({
            name,
            attributes: Object.fromEntries(attributes.map(({key, value}: {key: string, value: object}) => [key, Object.values(value)[0]])),
        }));
    const stop = () => new Promise(resolve => {
        server.close(resolve);
        server.closeAllConnections();
    });
    return {raw, spans, stop};
}

export type Collector = Awaited<ReturnType<typeof startCollector>>;

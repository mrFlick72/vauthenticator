import {BrowserContext, expect} from '@playwright/test';
import {createServer} from 'node:http';
import {serverLogs} from './stack';

/** The port of the collector in e2e/auth-server/application.yml and e2e/management-ui.env. */
const COLLECTOR_PORT = 4398;
/** The key the pages send, in the same files. */
const INGEST_KEY = 'e2e-ingest-key';

export interface SentSpan {
    traceId: string;
    spanId: string;
    parentSpanId?: string;
    service: string;
    name: string;
    attributes: Record<string, unknown>;
}

/**
 * Listens as the collector and keeps what the pages send; `raw` is every body as it was sent, to look for what must not
 * be there. A real server, since playwright cannot intercept what a page sends while it is being left. Every page of
 * the run reports here, so only the `telemetry` project, which runs alone, may use it. It refuses what comes without the
 * ingest key it accepts, and counts it in `refused`.
 */
export async function startCollector(accepted = INGEST_KEY) {
    const raw: string[] = [];
    let refused = 0;
    const server = createServer((request, response) => {
        let body = '';
        request.on('data', chunk => body += chunk);
        request.on('end', () => {
            const allowed = request.method === 'OPTIONS' || request.headers.authorization === `Bearer ${accepted}`;
            if (!allowed) {
                refused++;
            } else if (request.method === 'POST') {
                raw.push(body);
            }
            response.writeHead(allowed ? 200 : 401, {
                'access-control-allow-origin': '*', 'access-control-allow-headers': 'authorization, content-type',
            }).end('{}');
        });
    });
    await new Promise<void>((resolve, reject) => server.once('error', reject).listen(COLLECTOR_PORT, resolve));

    const spans = (): SentSpan[] => raw.flatMap(body => JSON.parse(body).resourceSpans).flatMap(spansOf);
    const stop = () => new Promise(resolve => {
        server.close(resolve);
        server.closeAllConnections();
    });
    return {raw, spans, refused: () => refused, stop};
}

export type Collector = Awaited<ReturnType<typeof startCollector>>;

/** What the servers would have sent to a collector since then: their agent writes it to their log (docker-compose.yml). */
export function sentByServers(since: Date) {
    // the agent puts its own prefix before the JSON
    const raw = serverLogs(since).split('\n').filter(line => line.includes('{"resource":'))
        .map(line => line.slice(line.indexOf('{"resource":')));
    return {raw, spans: raw.flatMap(line => spansOf(JSON.parse(line)))};
}

/** What a search for the visit finds: every trace with a span that has its id. */
export function tracesOf(visit: string, spans: SentSpan[]) {
    const traces = new Set(spans.filter(span => span.attributes['session.id'] === visit).map(span => span.traceId));
    return spans.filter(span => traces.has(span.traceId));
}

/** The spans outside a tree: every span of a page is directly below the page, which is the root of its trace. */
export function outsideTheirPage(spans: SentSpan[]) {
    const pages = new Map(spans.filter(span => span.name.startsWith('page ')).map(page => [page.traceId, page]));
    return spans.filter(span => {
        const page = pages.get(span.traceId);
        const inPlace = span === page ? !span.parentSpanId : span.parentSpanId === page?.spanId;
        return !page || !inPlace || span.attributes['page.name'] !== page.attributes['page.name'];
    });
}

/** The id of the one visit both sites share in this browser. */
export async function visitIn(context: BrowserContext) {
    const visits = (await context.cookies()).filter(cookie => cookie.name === 'vauthenticator_visit').map(cookie => cookie.value);
    expect(visits).toEqual([expect.stringMatching(/^[0-9a-f]{32}$/)]);
    return visits[0];
}

type Attribute = {key: string, value: object};
type ResourceSpans = {
    resource: {attributes: Attribute[]},
    scopeSpans: {spans: {traceId: string, spanId: string, parentSpanId?: string, name: string, attributes?: Attribute[]}[]}[],
};

function spansOf({resource, scopeSpans}: ResourceSpans): SentSpan[] {
    const service = String(valuesOf(resource.attributes)['service.name']);
    return scopeSpans.flatMap(scope => scope.spans)
        .map(({traceId, spanId, parentSpanId, name, attributes}) => ({traceId, spanId, parentSpanId, service, name, attributes: valuesOf(attributes)}));
}

function valuesOf(attributes: Attribute[] = []): Record<string, unknown> {
    return Object.fromEntries(attributes.map(({key, value}) => [key, Object.values(value)[0]]));
}

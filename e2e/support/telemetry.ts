import {Page} from '@playwright/test';

/** `browser-telemetry.collector-url` of e2e/auth-server/application.yml: nothing listens there, the tests answer. */
export const COLLECTOR_URL = 'http://local.api.vauthenticator.com:4318';

export interface SentSpan {
    name: string;
    attributes: Record<string, unknown>;
}

/** Collects what the page sends to the collector. `raw` is every body as it was sent, to look for what must not be there. */
export async function collectTelemetry(page: Page) {
    const raw: string[] = [];
    await page.route(`${COLLECTOR_URL}/v1/traces`, async route => {
        const body = route.request().postData();
        if (body) {
            raw.push(body);
        }
        await route.fulfill({
            status: 200, contentType: 'application/json', body: '{}',
            headers: {'access-control-allow-origin': '*', 'access-control-allow-headers': '*'},
        });
    });
    const spans = (): SentSpan[] => raw.flatMap(body => JSON.parse(body).resourceSpans)
        .flatMap(resource => resource.scopeSpans)
        .flatMap(scope => scope.spans)
        .map(({name, attributes}) => ({
            name,
            attributes: Object.fromEntries(attributes.map(({key, value}: {key: string, value: object}) => [key, Object.values(value)[0]])),
        }));
    return {raw, spans};
}

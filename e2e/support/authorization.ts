import {APIRequestContext, expect, Page} from '@playwright/test';
import {ClientApplication} from '../pages/client-application-editor-page';
import {AUTH_SERVER_URL} from '../playwright.config';
import {AdminApi, basic} from './admin-api';
import {aClientApplication} from './client-applications';
import {uniqueId} from './unique';

/** A client app of its own, registered with these scopes, that the account holder's browser can log in to. */
export async function registeredClientApplication(request: APIRequestContext, ...scopes: string[]) {
    const clientAppId = uniqueId();
    const app = aClientApplication({
        clientAppId,
        scopes: ['openid', ...scopes],
        // a reserved domain no app lives on: the code is read from the redirect, nothing has to answer it
        webServerRedirectUri: `https://${clientAppId}.invalid/callback`,
    });
    await (await AdminApi.create(request)).saveClientApplication(app);
    return app;
}

export function authorizationUrl(app: ClientApplication) {
    const query = new URLSearchParams({response_type: 'code', client_id: app.clientAppId, scope: 'openid', redirect_uri: app.webServerRedirectUri});
    return `${AUTH_SERVER_URL}/oauth2/authorize?${query}`;
}

/**
 * The code the app receives; call it before the step that completes the login. Read from the browser's request:
 * `page.route` does not see the target of a redirect. Resolves once that navigation is over, so that the next
 * `goto` cannot be interrupted by it.
 */
export async function codeSentTo(page: Page, app: ClientApplication, options: {timeout?: number} = {}) {
    const redirected = (url: string) => url.startsWith(`${app.webServerRedirectUri}?`);
    const [callback] = await Promise.all([
        page.waitForRequest(request => redirected(request.url()), options),
        // the browser's error page, as nothing answers there; the callback itself if something does
        page.waitForEvent('framenavigated', {
            predicate: frame => frame === page.mainFrame() &&
                (frame.url().startsWith('chrome-error:') || redirected(frame.url())),
            ...options,
        }),
    ]);
    const code = new URL(callback.url()).searchParams.get('code');
    expect(code).toBeTruthy();
    return code!;
}

export async function exchangeCode(request: APIRequestContext, app: ClientApplication, code: string) {
    const response = await request.post(`${AUTH_SERVER_URL}/oauth2/token`, {
        form: {grant_type: 'authorization_code', code, redirect_uri: app.webServerRedirectUri},
        headers: {Authorization: basic(app.clientAppId, app.secret!)},
    });
    expect(response.ok()).toBe(true);
    return await response.json() as {access_token: string, id_token: string};
}

export async function userInfo(request: APIRequestContext, accessToken: string) {
    const response = await request.get(`${AUTH_SERVER_URL}/userinfo`, {headers: {Authorization: `Bearer ${accessToken}`}});
    expect(response.ok()).toBe(true);
    return response.json();
}

export function claimsOf(jwt: string) {
    return JSON.parse(Buffer.from(jwt.split('.')[1], 'base64url').toString());
}

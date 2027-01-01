import {expect, test} from '@playwright/test';
import {AUTH_SERVER_URL, MANAGEMENT_UI_URL} from '../playwright.config';
import {AdminHomePage} from '../pages/admin-home-page';
import {FailurePage} from '../pages/failure-page';
import {LoginPage} from '../pages/login-page';
import {ResetPasswordPage} from '../pages/reset-password-page';
import {ADMIN_ACCOUNT, signUpActiveAccount} from '../support/accounts';
import {AdminApi} from '../support/admin-api';
import {aClientApplication} from '../support/client-applications';
import {accessToken} from '../support/session';
import {linkEmailedTo} from '../support/stack';
import {Collector, outsideTheirPage, sentByServers, startCollector, tracesOf, visitIn} from '../support/telemetry';

// what the pages report to the collector, and what must never be in it (#499, docs/adr/0005)

let telemetry: Collector;

test.beforeEach(async () => {
    telemetry = await startCollector();
});

test.afterEach(async () => {
    await telemetry.stop();
});

test.describe('auth-server pages', () => {
    test.use({storageState: {cookies: [], origins: []}});

    test('a page with a ticket in its address reports its work by known names only', async ({page}) => {
        const ticket = 'e2e-secret-ticket';
        const password = 'e2e-secret-password';
        const traceparents: (string | undefined)[] = [];
        page.on('request', request => {
            if (request.url().includes('/api/reset-password/')) {
                traceparents.push(request.headers()['traceparent']);
            }
        });

        const resetPassword = new ResetPasswordPage(page);
        await resetPassword.goto(ticket);
        await resetPassword.newPassword.fill(password);
        await resetPassword.submit.click();

        await expect.poll(() => telemetry.spans().map(span => span.name), {timeout: 15_000})
            .toEqual(expect.arrayContaining(['page reset password', 'load reset password', 'click', 'PUT /api/reset-password/{ticket}']));
        expect(telemetry.spans().filter(span => span.name.startsWith('page '))).toHaveLength(1);
        expect(outsideTheirPage(telemetry.spans())).toEqual([]);
        expect(telemetry.spans().every(span => span.attributes['page.name'] === 'reset password')).toBe(true);
        expect(telemetry.raw.join()).not.toContain(ticket);
        expect(telemetry.raw.join()).not.toContain(password);
        expect(traceparents).toEqual([expect.stringMatching(/^00-\w{32}-\w{16}-01$/)]);
    });

    test('a page that crashes reports it, without the message', async ({page}) => {
        await page.route('**/login_bundle.js', async route => {
            const response = await route.fetch();
            const breakMessages = "document.getElementById('i18nMessages').textContent = 'e2e-secret';";
            await route.fulfill({response, body: breakMessages + await response.text()});
        });

        await page.goto(`${AUTH_SERVER_URL}/login`);
        await expect(new FailurePage(page).pageCrashed).toBeVisible();

        await expect.poll(() => telemetry.spans().filter(span => span.name === 'uncaught error'), {timeout: 15_000}).not.toEqual([]);
        const [crash] = telemetry.spans().filter(span => span.name === 'uncaught error');
        expect(crash.attributes).toMatchObject({'error.type': 'SyntaxError', 'page.name': 'login'});
        expect(crash.attributes['code.stacktrace']).toMatch(/login_bundle\.js:\d+:\d+/);
        expect(telemetry.raw.join()).not.toContain('e2e-secret');
    });

    test('a page whose script cannot be downloaded reports it', async ({page}) => {
        await page.route('**/login_bundle.js', route => route.abort());

        await page.goto(`${AUTH_SERVER_URL}/login`);

        await expect.poll(() => telemetry.spans().find(span => span.name === 'uncaught error')?.attributes, {timeout: 15_000})
            .toMatchObject({'error.type': 'ScriptNotLoaded', 'code.stacktrace': 'login_bundle.js', 'page.name': 'login'});
    });
});

test.describe('management ui', () => {
    test('a visit to every section is reported by known names only', async ({page, request}) => {
        const account = await signUpActiveAccount(request);
        const codes: string[] = [];
        const traced = new Map<string, boolean>();
        page.on('request', sent => {
            const url = new URL(sent.url());
            if (url.pathname === '/callback') {
                codes.push(url.searchParams.get('code') ?? '');
            }
            traced.set(url.pathname, 'traceparent' in sent.headers());
        });

        const home = new AdminHomePage(page);
        await home.goto();
        await home.openClientApplications();
        await home.goto();
        await home.openRoles();
        await home.goto();
        await (await home.openKeys()).table.showAllRows();
        await home.goto();
        await (await home.openEmailTemplates()).load('WELCOME');
        await home.goto();
        await (await home.openSmsTemplates()).load('MFA');
        await home.goto();
        const editor = await (await home.openAccounts()).find(account.email);
        await editor.waitForAccount();
        const lifecycle = await editor.openPasswordLifecycle();
        await expect(lifecycle.accountRules.account).toHaveValue(account.email);

        await expect.poll(() => telemetry.spans().map(span => span.name), {timeout: 15_000})
            .toEqual(expect.arrayContaining([
                'page callback', 'POST /oauth2/token', 'page home', 'load home', 'click', 'GET /userinfo',
                'GET /api/client-applications', 'GET /api/roles', 'GET /api/keys', 'GET /api/email-template/{type}',
                'GET /api/sms-template/{type}', 'GET /api/admin/accounts/{email}/email',
            ]));
        expect(telemetry.spans().filter(span => JSON.stringify(span).includes('unknown'))).toEqual([]);
        // one tree for each page opened, also where the page changed without loading a document
        expect(outsideTheirPage(telemetry.spans())).toEqual([]);

        expect(codes[0]).toBeTruthy();
        const secrets = [...codes, account.email, encodeURIComponent(account.email), await accessToken(page) as string];
        expect(secrets.filter(secret => telemetry.raw.join().includes(secret))).toEqual([]);

        expect(traced.get('/oauth2/token')).toBe(true);
        expect(traced.get('/api/roles')).toBe(true);
        expect(traced.get('/api/email-template/WELCOME')).toBe(true);
        expect(traced.get('/config.json')).toBe(false);
    });

    test('a login that fails on its way back is reported', async ({page}) => {
        await page.route(`${AUTH_SERVER_URL}/oauth2/token`, route => route.abort());

        await new AdminHomePage(page).goto();
        await expect(new FailurePage(page).loginFailed).toBeVisible();

        await expect.poll(() => telemetry.spans().find(span => span.name === 'POST /oauth2/token')?.attributes, {timeout: 15_000})
            .toMatchObject({'error.type': 'TypeError', 'page.name': 'callback'});
    });

    test('a collector that refuses the ingest key does not affect the page', async ({page}) => {
        await telemetry.stop();
        telemetry = await startCollector('another-key');
        const errors: Error[] = [];
        page.on('pageerror', error => errors.push(error));

        const home = new AdminHomePage(page);
        await home.goto();
        await expect.poll(() => telemetry.refused(), {timeout: 15_000}).toBeGreaterThan(0);

        await (await home.openKeys()).table.showAllRows();
        expect(errors).toEqual([]);
        expect(telemetry.raw).toEqual([]);
    });

    test('a page whose code cannot be downloaded is reported', async ({page}) => {
        const home = new AdminHomePage(page);
        await home.goto();
        await home.openRoles();
        await home.goto();
        await expect(home.clientApplicationSection).toBeVisible();
        await page.route(`${MANAGEMENT_UI_URL}/**/*.js`, route => route.abort());

        await home.section('roles').click();
        await expect(new FailurePage(page).pageCrashed).toBeVisible();

        await expect.poll(() => telemetry.spans().filter(span => span.name === 'uncaught error')
            .map(span => span.attributes['error.type']), {timeout: 15_000}).toContain('ChunkLoadError');
    });
});

// a search for one id finds every step, in the browser and in the servers (#511)
test.describe('a visit', () => {
    test.use({storageState: {cookies: [], origins: []}});

    let start: Date;
    const found = (visit: string) => tracesOf(visit, [...telemetry.spans(), ...sentByServers(start).spans]);
    const steps = (visit: string) => found(visit).map(span => `${span.service}: ${span.name}`);
    const visitsIn = (visit: string) => new Set(found(visit).map(span => span.attributes['session.id']).filter(Boolean));
    const sentOf = (secrets: string[]) => {
        const sent = [...telemetry.raw, ...sentByServers(start).raw].join();
        return secrets.filter(secret => sent.includes(secret));
    };

    test('ties a login together', async ({page, context}) => {
        start = new Date();
        const codes: string[] = [];
        page.on('request', request => {
            const url = new URL(request.url());
            if (url.pathname === '/callback') {
                codes.push(url.searchParams.get('code') ?? '');
            }
        });

        const home = new AdminHomePage(page);
        await home.goto();
        await new LoginPage(page).login(ADMIN_ACCOUNT.email, ADMIN_ACCOUNT.password);
        await expect(home.clientApplicationSection).toBeVisible();
        const visit = await visitIn(context);

        await expect.poll(() => steps(visit), {timeout: 20_000}).toEqual(expect.arrayContaining([
            'vauthenticator-management-ui: load home',
            'vauthenticator: GET /login',
            'vauthenticator-pages: load login',
            'vauthenticator-management-ui: load callback',
            'vauthenticator-management-ui: POST /oauth2/token',
            'vauthenticator: INSERT oauth2_authorization',
            'vauthenticator-identity: POST /internal/password-check',
        ]));
        // the submitted form, which no traceparent can tie to a page: the token request is in a trace of its page
        await expect.poll(() => {
            const spans = found(visit);
            const fromPages = new Set(spans.filter(span => ['vauthenticator-management-ui', 'vauthenticator-pages'].includes(span.service)).map(span => span.traceId));
            return spans.filter(span => span.name === 'POST /*' && !fromPages.has(span.traceId)).length;
        }, {timeout: 20_000}).toBe(1);
        expect(visitsIn(visit)).toEqual(new Set([visit]));

        expect(codes[0]).toBeTruthy();
        expect(sentOf([...codes, ADMIN_ACCOUNT.email, ADMIN_ACCOUNT.password])).toEqual([]);
    });

    test('ties a password reset together, its email included', async ({page, context, request}) => {
        const account = await signUpActiveAccount(request);
        // the login page offers the reset only to a client application with this scope, which the management ui has not
        const client = aClientApplication({scopes: ['openid', 'admin:reset-password']});
        await (await AdminApi.create(request)).saveClientApplication(client);
        start = new Date();

        await page.goto(`${AUTH_SERVER_URL}/oauth2/authorize?${new URLSearchParams({
            response_type: 'code', client_id: client.clientAppId, redirect_uri: client.webServerRedirectUri, scope: 'openid', state: 'e2e',
        })}`);
        await (await new LoginPage(page).forgotPassword()).request(account.email);
        let link = '';
        await expect.poll(() => link = linkEmailedTo(account.email, '/reset-password/') ?? '', {timeout: 30_000}).toBeTruthy();
        const ticket = link.split('/').pop() as string;
        const newPassword = 'New-Secret!12';
        const resetPassword = new ResetPasswordPage(page);
        await resetPassword.goto(ticket);
        await resetPassword.reset(newPassword);
        const visit = await visitIn(context);

        await expect.poll(() => steps(visit), {timeout: 20_000}).toEqual(expect.arrayContaining([
            'vauthenticator-pages: load login',
            'vauthenticator: GET /reset-password/reset-password-challenge-sender',
            'vauthenticator-pages: PUT /api/reset-password-challenge',
            'vauthenticator: PUT /api/reset-password-challenge',
            'vauthenticator-identity: POST /internal/reset-password-challenge',
            'vauthenticator-communication: JavaMailEMailDelivery.deliver',
            'vauthenticator: GET /reset-password/{ticket}',
            'vauthenticator-pages: PUT /api/reset-password/{ticket}',
            'vauthenticator: PUT /api/reset-password/{ticket}',
            'vauthenticator-identity: POST /internal/password-reset',
            'vauthenticator-pages: load successful password reset',
        ]));
        expect(visitsIn(visit)).toEqual(new Set([visit]));
        expect(sentOf([ticket, newPassword, account.email, encodeURIComponent(account.email)])).toEqual([]);
    });
});

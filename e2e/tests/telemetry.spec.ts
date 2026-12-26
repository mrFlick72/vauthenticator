import {expect, test} from '@playwright/test';
import {AUTH_SERVER_URL} from '../playwright.config';
import {FailurePage} from '../pages/failure-page';
import {ResetPasswordPage} from '../pages/reset-password-page';
import {collectTelemetry} from '../support/telemetry';

// what the pages report to the collector, and what must never be in it (#499, docs/adr/0005)

test.use({storageState: {cookies: [], origins: []}});

test('a page with a ticket in its address reports its work by known names only', async ({page}) => {
    const telemetry = await collectTelemetry(page);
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
        .toEqual(expect.arrayContaining(['load reset password', 'click', 'PUT /api/reset-password/{ticket}']));
    expect(telemetry.spans().every(span => span.attributes['page.name'] === 'reset password')).toBe(true);
    expect(telemetry.raw.join()).not.toContain(ticket);
    expect(telemetry.raw.join()).not.toContain(password);
    expect(traceparents).toEqual([expect.stringMatching(/^00-\w{32}-\w{16}-01$/)]);
});

test('a page that crashes reports it, without the message', async ({page}) => {
    const telemetry = await collectTelemetry(page);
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
    const telemetry = await collectTelemetry(page);
    await page.route('**/login_bundle.js', route => route.abort());

    await page.goto(`${AUTH_SERVER_URL}/login`);

    await expect.poll(() => telemetry.spans().find(span => span.name === 'uncaught error')?.attributes, {timeout: 15_000})
        .toMatchObject({'error.type': 'ScriptNotLoaded', 'code.stacktrace': 'login_bundle.js', 'page.name': 'login'});
});

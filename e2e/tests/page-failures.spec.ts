import {expect, Page, test} from '@playwright/test';
import {AUTH_SERVER_URL, MANAGEMENT_UI_URL} from '../playwright.config';
import {AdminHomePage} from '../pages/admin-home-page';
import {FailurePage} from '../pages/failure-page';
import {LoginPage} from '../pages/login-page';
import {failApiCall} from '../support/api-failures';
import {replaceAccessToken, trackAuthorizeNavigations} from '../support/session';

// a page that cannot be shown says so and offers a way on, instead of staying blank or redirecting forever (#504)

test('a management ui page whose code cannot be downloaded shows a message, and a reload recovers', async ({page}) => {
    // a first visit logs in; the second has its tokens, so no redirect replaces the page under the test
    const home = new AdminHomePage(page);
    await home.goto();
    await home.openRoles();
    await home.goto();
    await expect(home.clientApplicationSection).toBeVisible();
    const failure = new FailurePage(page);
    const scripts = `${MANAGEMENT_UI_URL}/**/*.js`;
    await page.route(scripts, route => route.abort());

    await home.section('roles').click();
    await expect(failure.pageCrashed).toBeVisible();

    await page.unroute(scripts);
    await failure.reload.click();
    await expect(failure.pageCrashed).toBeHidden();
    await expect(page).toHaveURL(/\/roles$/);
});

test('an auth-server page that crashes shows a message', async ({browser}) => {
    const context = await browser.newContext({storageState: {cookies: [], origins: []}});
    try {
        const page = await context.newPage();
        // messages the page cannot parse make it crash while rendering. The page's script breaks them: chrome does not
        // load the script of a page whose html is stubbed
        await page.route('**/login_bundle.js', async route => {
            const response = await route.fetch();
            const breakMessages = "document.getElementById('i18nMessages').textContent = 'not json';";
            await route.fulfill({response, body: breakMessages + await response.text()});
        });

        await page.goto(`${AUTH_SERVER_URL}/login`);

        await expect(new FailurePage(page).pageCrashed).toBeVisible();
    } finally {
        await context.close();
    }
});

async function openWithRejectedToken(page: Page) {
    const home = new AdminHomePage(page);
    await home.goto();
    const roles = await home.openRoles();
    await replaceAccessToken(page, 'not-a-token');
    return roles;
}

test('a token request the auth-server refuses stops at a message, and trying again logs in', async ({page}) => {
    const roles = await openWithRejectedToken(page);
    const failure = new FailurePage(page);
    const authorizations = trackAuthorizeNavigations(page);
    await failApiCall(page, 'POST', '/oauth2/token', 400, '{"error":"invalid_grant"}');

    await page.reload();
    await expect(failure.loginFailed).toBeVisible();
    expect(authorizations).toHaveLength(1);

    await page.unrouteAll();
    await failure.tryAgain.click();
    await expect(roles.table.rowsPerPage).toBeVisible();
});

test('a token request that gets no answer shows a message', async ({page}) => {
    await openWithRejectedToken(page);
    await page.route(`${AUTH_SERVER_URL}/oauth2/token`, route => route.abort());

    await page.reload();

    await expect(new FailurePage(page).loginFailed).toBeVisible();
});

test('a callback with an error only the admin can act on shows a message', async ({page}) => {
    await page.goto('/callback?error=access_denied');

    await expect(new FailurePage(page).loginFailed).toBeVisible();
});

test('trying again without a session leads to the login form', async ({browser}) => {
    const context = await browser.newContext({baseURL: MANAGEMENT_UI_URL, storageState: {cookies: [], origins: []}});
    try {
        const page = await context.newPage();
        await page.goto('/callback?error=server_error');

        await new FailurePage(page).tryAgain.click();

        await expect(new LoginPage(page).username).toBeVisible();
    } finally {
        await context.close();
    }
});

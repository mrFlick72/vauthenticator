import {expect, test} from '@playwright/test';
import {LoginPage} from '../pages/login-page';
import {signUpActiveAccount} from '../support/accounts';
import {authorizationUrl, codeSentTo, exchangeCode, registeredClientApplication} from '../support/authorization';
import {startIdentityServer, stopIdentityServer} from '../support/stack';

// the authorization server without the identity server: nobody can log in, and nobody is told the password is wrong
test.describe.configure({timeout: 180_000});

// also after a failure: the stack may be kept
test.afterEach(async () => {
    test.setTimeout(180_000);
    await startIdentityServer();
});

test('a login says the service is unavailable, and works once the identity server is back', async ({page, request}) => {
    const app = await registeredClientApplication(request);
    const account = await signUpActiveAccount(request);
    const login = new LoginPage(page);
    await page.goto(authorizationUrl(app));
    await expect(page).toHaveURL(/\/login$/);

    stopIdentityServer();
    await login.attempt(account.email, account.password);
    await expect(page).toHaveURL(/\/login\?unavailable$/);
    await expect(login.failure).toContainText('The service is not available right now');

    await startIdentityServer();
    await expect(async () => {
        // the authorization server may look for the old address for some seconds more
        await page.goto(authorizationUrl(app));
        const [code] = await Promise.all([codeSentTo(page, app, {timeout: 10_000}), login.login(account.email, account.password)]);
        await exchangeCode(request, app, code);
    }).toPass({timeout: 60_000});
});

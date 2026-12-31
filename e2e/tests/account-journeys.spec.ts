import {APIRequestContext, expect, Page, test} from '@playwright/test';
import {ClientApplication} from '../pages/client-application-editor-page';
import {LoginPage} from '../pages/login-page';
import {MfaPage} from '../pages/mfa-page';
import {ResetPasswordPage} from '../pages/reset-password-page';
import {anAccount, LOGIN_FAILED_URL, signUpActiveAccount, TestAccount} from '../support/accounts';
import {AdminApi} from '../support/admin-api';
import {authorizationUrl, claimsOf, codeSentTo, exchangeCode, registeredClientApplication, userInfo} from '../support/authorization';
import {linkEmailedTo, mfaCodeEmailedTo, putInGroup} from '../support/stack';

// what an account holder and a client app see of an account, from the authorization request to the tokens
test.use({storageState: {cookies: [], origins: []}});
// several logins and emails each, early in a run on a cold stack: the default would not even cover one email wait
test.describe.configure({timeout: 90_000});

// emails go through kafka and the communication server
const EMAIL_TIMEOUT = {timeout: 30_000};

/** A browser with no session, sent to the login page by the app. */
async function openLogin(page: Page, app: ClientApplication) {
    await page.context().clearCookies();
    await page.goto(authorizationUrl(app));
    await expect(page).toHaveURL(/\/login$/);
    return new LoginPage(page);
}

async function expectRefused(page: Page, app: ClientApplication, {email, password}: TestAccount) {
    const login = await openLogin(page, app);
    await login.attempt(email, password);
    await expect(page).toHaveURL(LOGIN_FAILED_URL);
    await expect(login.failure).toBeVisible();
}

async function logIn(page: Page, app: ClientApplication, {email, password}: TestAccount) {
    const login = await openLogin(page, app);
    const [code] = await Promise.all([codeSentTo(page, app), login.login(email, password)]);
    return code;
}

async function emailedLink(email: string, path: string) {
    let link: string | undefined;
    await expect.poll(() => (link = linkEmailedTo(email, path)), EMAIL_TIMEOUT).toBeDefined();
    return link!;
}

async function verifyEmail(page: Page, email: string) {
    const answer = await page.goto(await emailedLink(email, '/email-verify/'));
    expect(answer!.ok()).toBe(true);
}

/** Verified through the emailed link: the email is then the MFA device of the first login that needs one. */
async function signUpVerifiedAccount(page: Page, request: APIRequestContext) {
    const account = anAccount();
    await (await AdminApi.create(request)).signUp(account.email, account.password);
    await verifyEmail(page, account.email);
    return account;
}

/** Logs in with the password and stops at the MFA challenge, with the code that was emailed for it. */
async function loginUpToMfa(page: Page, app: ClientApplication, {email, password}: TestAccount) {
    const login = await openLogin(page, app);
    // a boolean, so that a failure does not print the code
    expect(mfaCodeEmailedTo(email) === undefined).toBe(true);
    await login.login(email, password);
    await expect(page).toHaveURL(/\/mfa-challenge$/);
    let mfaCode: string | undefined;
    await expect.poll(() => (mfaCode = mfaCodeEmailedTo(email)) !== undefined, EMAIL_TIMEOUT).toBe(true);
    return {mfa: new MfaPage(page), mfaCode: mfaCode!};
}

async function requestPasswordReset(page: Page, app: ClientApplication, email: string) {
    const login = await openLogin(page, app);
    const resetRequest = await login.forgotPassword();
    await resetRequest.request(email);
    return emailedLink(email, '/reset-password/');
}

test('a person signs up, verifies the email and logs in', async ({page, request}) => {
    const app = await registeredClientApplication(request, 'admin:signup');
    const account = anAccount();

    const signUp = await (await openLogin(page, app)).signUp();
    await signUp.signUp(account.email, account.password);
    await expectRefused(page, app, account);

    await verifyEmail(page, account.email);

    const tokens = await exchangeCode(request, app, await logIn(page, app, account));
    expect(claimsOf(tokens.id_token).sub).toBe(account.email);
});

test('a verified email receives the MFA code at the first login to an app that requires it', async ({page, request}) => {
    const app = await registeredClientApplication(request, 'mfa:always', 'mfa:enrollment');
    const account = await signUpVerifiedAccount(page, request);

    const {mfa, mfaCode} = await loginUpToMfa(page, app, account);
    const [code] = await Promise.all([codeSentTo(page, app), mfa.verify(mfaCode)]);

    const tokens = await exchangeCode(request, app, code);
    expect(claimsOf(tokens.id_token).sub).toBe(account.email);
});

test('a wrong MFA code is refused and the right one is accepted', async ({page, request}) => {
    const app = await registeredClientApplication(request, 'mfa:always', 'mfa:enrollment');
    const account = await signUpVerifiedAccount(page, request);
    const {mfa, mfaCode} = await loginUpToMfa(page, app, account);

    await mfa.verify(mfaCode.replace(/.$/, last => String((Number(last) + 1) % 10)));
    await expect(page).toHaveURL(/\/mfa-challenge\?error$/);
    await expect(mfa.failure).toBeVisible();

    const [code] = await Promise.all([codeSentTo(page, app), mfa.verify(mfaCode)]);
    await exchangeCode(request, app, code);
});

test('a forgotten password is reset, and only the new one works', async ({page, request}) => {
    const app = await registeredClientApplication(request, 'admin:reset-password');
    const account = await signUpActiveAccount(request);
    const changed = {...account, password: 'NewSecret!12'};

    await page.goto(await requestPasswordReset(page, app, account.email));
    await new ResetPasswordPage(page).reset(changed.password);

    await expectRefused(page, app, account);
    await exchangeCode(request, app, await logIn(page, app, changed));
});

test('a reset link works once', async ({page, request}) => {
    const app = await registeredClientApplication(request, 'admin:reset-password');
    const account = await signUpActiveAccount(request);
    const changed = {...account, password: 'NewSecret!12'};
    // never used before and as strong: only the spent link can be the reason to refuse it
    const again = {...account, password: 'OtherSecret!12'};

    const link = await requestPasswordReset(page, app, account.email);
    const reset = new ResetPasswordPage(page);
    await page.goto(link);
    await reset.reset(changed.password);

    await page.goto(link);
    await reset.choose(again.password);

    await expect(reset.failure).toBeVisible();
    await expectRefused(page, app, again);
    await exchangeCode(request, app, await logIn(page, app, changed));
});

test('five wrong passwords lock the account, and the right one is refused while the lock lasts', async ({page, request}) => {
    const app = await registeredClientApplication(request);
    const account = await signUpActiveAccount(request);
    const wrong = {...account, password: 'Wrong!12'};
    const failTimes = async (times: number) => {
        for (let attempt = 0; attempt < times; attempt++) {
            await expectRefused(page, app, wrong);
        }
    };

    // four do not lock, and the right password then starts the count again
    await failTimes(4);
    await exchangeCode(request, app, await logIn(page, app, account));

    await failTimes(5);
    await expectRefused(page, app, account);
});

test('a group of the account is in its access and id tokens', async ({page, request}) => {
    const app = await registeredClientApplication(request);
    const account = await signUpActiveAccount(request);
    const group = putInGroup(account.email);

    const tokens = await exchangeCode(request, app, await logIn(page, app, account));

    expect(claimsOf(tokens.access_token).groups).toEqual([group]);
    expect(claimsOf(tokens.id_token).groups).toEqual([group]);
    // userinfo has no groups claim today, so there is nothing about groups to hold it to
    expect((await userInfo(request, tokens.access_token)).sub).toBe(account.email);
});

import {Locator, Page} from '@playwright/test';
import {ResetPasswordRequestPage} from './reset-password-request-page';
import {SignUpPage} from './sign-up-page';

// auth-server login form, reached through the /oauth2/authorize redirect
export class LoginPage {
    readonly username: Locator;
    readonly password: Locator;
    readonly loginButton: Locator;
    readonly failure: Locator;

    constructor(private readonly page: Page) {
        this.username = page.locator('#username');
        this.password = page.locator('#password');
        this.loginButton = page.getByRole('button', {name: 'Login'});
        this.failure = page.getByRole('alert');
    }

    async login(username: string, password: string) {
        await this.username.fill(username);
        await this.password.fill(password);
        await this.loginButton.click();
    }

    /** For a refused attempt: resolves once the answer is on screen, so that the next one does not type into the old page. */
    async attempt(username: string, password: string) {
        const answered = this.page.waitForEvent('load');
        await this.login(username, password);
        await answered;
    }

    /** The link is there only for a client application with the scope `admin:signup`. */
    async signUp() {
        await this.page.locator('a[href$="/sign-up"]').click();
        await this.page.waitForURL('**/sign-up');
        return new SignUpPage(this.page);
    }

    /** The link is there only for a client application with the scope `admin:reset-password`. */
    async forgotPassword() {
        await this.page.locator('a[href$="/reset-password-challenge-sender"]').click();
        await this.page.waitForURL('**/reset-password/reset-password-challenge-sender');
        return new ResetPasswordRequestPage(this.page);
    }
}

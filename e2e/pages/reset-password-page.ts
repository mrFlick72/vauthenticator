import {Locator, Page} from '@playwright/test';
import {AUTH_SERVER_URL} from '../playwright.config';

/** The auth-server page an account holder reaches from the reset-password email, with the ticket in its address. */
export class ResetPasswordPage {
    readonly newPassword: Locator;
    readonly submit: Locator;
    readonly failure: Locator;

    constructor(private readonly page: Page) {
        this.newPassword = page.locator('input[type=password]');
        this.submit = page.getByRole('button');
        this.failure = page.getByRole('alert');
    }

    async goto(ticket: string) {
        await this.page.goto(`${AUTH_SERVER_URL}/reset-password/${ticket}`);
    }

    /** Submits without expecting an outcome; `reset` is for a link that is expected to work. */
    async choose(newPassword: string) {
        await this.newPassword.fill(newPassword);
        await this.submit.click();
    }

    async reset(newPassword: string) {
        await this.choose(newPassword);
        await this.page.waitForURL('**/reset-password/successful-password-reset');
    }
}

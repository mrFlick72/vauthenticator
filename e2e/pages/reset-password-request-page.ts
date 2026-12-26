import {Locator, Page} from '@playwright/test';

/** The auth-server page, reached from the login page, that emails an account holder the reset-password link. */
export class ResetPasswordRequestPage {
    readonly email: Locator;
    readonly submit: Locator;

    constructor(private readonly page: Page) {
        this.email = page.locator('#email');
        this.submit = page.getByRole('button');
    }

    async request(email: string) {
        await this.email.fill(email);
        await this.submit.click();
        await this.page.waitForURL('**/reset-password/successful-reset-password-email-challenge');
    }
}

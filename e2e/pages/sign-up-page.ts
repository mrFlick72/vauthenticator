import {Locator, Page} from '@playwright/test';

/** The auth-server page where a person creates an account, reached from the login page. */
export class SignUpPage {
    readonly email: Locator;
    readonly password: Locator;
    readonly firstName: Locator;
    readonly lastName: Locator;
    readonly submit: Locator;

    constructor(private readonly page: Page) {
        this.email = page.locator('#email');
        this.password = page.locator('#password');
        this.firstName = page.locator('#firstName');
        this.lastName = page.locator('#lastName');
        this.submit = page.getByRole('button', {name: 'Sign Up'});
    }

    async signUp(email: string, password: string) {
        await this.email.fill(email);
        await this.password.fill(password);
        await this.firstName.fill('E2E');
        await this.lastName.fill('Account');
        await this.submit.click();
        await this.page.waitForURL('**/sign-up/succeeded');
    }
}

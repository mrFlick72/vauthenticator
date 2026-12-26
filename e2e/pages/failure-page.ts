import {Locator, Page} from '@playwright/test';

// what a screen of the management ui or the auth-server shows in place of a page that cannot be shown
export class FailurePage {
    readonly pageCrashed: Locator;
    readonly loginFailed: Locator;
    readonly reload: Locator;
    readonly tryAgain: Locator;

    constructor(page: Page) {
        this.pageCrashed = page.getByRole('alert').filter({hasText: 'Something went wrong'});
        this.loginFailed = page.getByRole('alert').filter({hasText: 'Login failed'});
        this.reload = page.getByRole('button', {name: 'Reload'});
        this.tryAgain = page.getByRole('button', {name: 'Try again'});
    }
}

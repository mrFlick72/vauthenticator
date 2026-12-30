import {Locator, Page} from '@playwright/test';

/** The auth-server page that asks for the code sent to the account holder's MFA device. */
export class MfaPage {
    readonly code: Locator;
    readonly submit: Locator;
    readonly failure: Locator;
    private readonly chosenDevice: Locator;

    constructor(private readonly page: Page) {
        this.code = page.locator('#mfa-code');
        this.submit = page.getByRole('button', {name: 'Login'});
        this.failure = page.getByRole('alert');
        this.chosenDevice = page.locator('input[name="mfa-device-id"]:not([value=""])');
    }

    async verify(code: string) {
        // the page fills the device in after loading the account's: sent before, even the right code is refused
        await this.chosenDevice.waitFor({state: 'attached'});
        await this.code.fill(code);
        await this.submit.click();
    }
}

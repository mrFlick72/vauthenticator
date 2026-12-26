import {describe, expect, test} from "vitest"
import {Names} from "../src/names"

const names = new Names({
    page: {"/reset-password/{ticket}": "reset password", "/secure/admin/accounts": "accounts"},
    servers: ["/", "https://idp.example.com", "https://example.com/communication/"],
    calls: ["/api/keys/{id}", "/api/keys/rotate", "/api/admin/accounts/{email}/email", "/userinfo", "/oauth2/token"]
}, "https://ui.example.com/callback?code=SECRET")

describe("a page", () => {
    test("is reported by its name", () => {
        expect(names.ofPage("/reset-password/SECRET")).toBe("reset password")
        expect(names.ofPage("/secure/admin/accounts")).toBe("accounts")
    })
    test("nobody named is unknown", () => {
        expect(names.ofPage("/reset-password/SECRET/more")).toBe("unknown")
        expect(names.ofPage("/")).toBe("unknown")
    })
    test("keeps the one name it was given, whatever its address", () => {
        expect(new Names({page: "404_error", servers: [], calls: []}, "https://a.example").ofPage("/SECRET")).toBe("404_error")
    })
})

describe("a call", () => {
    test.each([
        ["https://idp.example.com/api/admin/accounts/a@b.com/email?x=SECRET", "/api/admin/accounts/{email}/email"],
        ["https://idp.example.com/api/admin/accounts/a%2Fb%40c.com/email", "/api/admin/accounts/{email}/email"],
        ["https://idp.example.com/api/keys/rotate", "/api/keys/rotate"],
        ["https://idp.example.com/api/keys/123", "/api/keys/{id}"],
        ["https://ui.example.com/userinfo", "/userinfo"],
        ["https://example.com/communication/api/keys/1", "/api/keys/{id}"]
    ])("%s is %s", (url, name) => expect(names.ofCall(url)).toBe(name))

    test.each([
        "https://idp.example.com/api/unlisted/SECRET",
        "https://elsewhere.example.com/api/keys/1",
        "https://idp.example.com.evil.com/api/keys/1",
        "https://example.com/other/api/keys/1",
        "undefined"
    ])("%s is unknown", url => expect(names.ofCall(url)).toBe("unknown"))
})

describe("traceparent", () => {
    test.each([
        "https://idp.example.com/api/unlisted",
        "https://idp.example.com/userinfo",
        "https://idp.example.com/oauth2/token",
        "https://example.com/communication/api/email-template"
    ])("goes to %s", url => expect(names.carriesTraceparent(url)).toBe(true))

    test.each([
        "https://idp.example.com/oauth2/authorize?client_id=a",
        "https://idp.example.com/.well-known/openid-configuration",
        "https://ui.example.com/config.json",
        "https://elsewhere.example.com/api/keys",
        "https://example.com/api/keys"
    ])("does not go to %s", url => expect(names.carriesTraceparent(url)).toBe(false))
})

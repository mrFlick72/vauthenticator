import {expect, test} from "vitest"
import {errorType, failureOf} from "../src/failure"

function thrown(name: string, message: string, stack: string) {
    return {name, message, stack}
}

test("an error is its type and positions, in Chrome", () => {
    const error = thrown("TypeError", "no account a@b.com", `TypeError: no account a@b.com
    at load (https://ui.example.com/admin.1f2e.js?v=SECRET:12:34)
    at async https://ui.example.com/admin.1f2e.js:56:78`)
    expect(failureOf(error)).toEqual({type: "TypeError", positions: "admin.1f2e.js:12:34\nadmin.1f2e.js:56:78"})
})

test("and in Firefox and Safari", () => {
    const error = thrown("TypeError", "no account a@b.com", "load@https://ui.example.com/admin.js:12:34\n@https://ui.example.com/admin.js:5:6\n")
    expect(failureOf(error).positions).toBe("admin.js:12:34\nadmin.js:5:6")
})

test("code written in a page does not give the page's address", () => {
    const error = thrown("Error", "x", "Error: x\n    at https://idp.example.com/reset-password/SECRET:3:9")
    expect(failureOf(error).positions).toBe("unknown:3:9")
})

test("a message that looks like a stack is not one", () => {
    const message = "first\n    at x (https://a.example/SECRET.js:1:2)"
    const error = thrown("Error", message, `Error: ${message}\n    at https://a.example/login_bundle.js:3:4`)
    expect(failureOf(error).positions).toBe("login_bundle.js:3:4")
})

test("what is thrown without being an error is only its kind", () => {
    expect(failureOf("SECRET")).toEqual({type: "string", positions: ""})
    expect(failureOf(undefined)).toEqual({type: "undefined", positions: ""})
    expect(failureOf({email: "SECRET"})).toEqual({type: "unknown", positions: ""})
})

test("an error's name is reported only when it looks like one", () => {
    expect(errorType("AbortError")).toBe("AbortError")
    expect(errorType("503")).toBe("503")
    expect(errorType("no account a@b.com")).toBe("unknown")
})

import assert from "node:assert/strict"
import {globSync, readFileSync} from "node:fs"
import {test} from "node:test"

// Telemetry reports a page or a call that is not in docker/telemetry.html.template as "unknown": whoever adds one finds
// out here.

const root = new URL("../", import.meta.url).pathname
const template = readFileSync(`${root}../docker/telemetry.html.template`, "utf8")
const settings = JSON.parse(/data-telemetry='(.*)'>/s.exec(template)[1].replace("${TELEMETRY_SAMPLING_RATE}", "1"))
const placeholders = path => path.replace(/\{[^}]*}/g, "{}")

/** Calls whose address is not written in the fetch. */
const ELSEWHERE = {"authorizationUrl": "/oauth2/authorize"}

test("every call is in the list, and the list has no other", () => {
    const calls = globSync("**/*.{ts,tsx}", {cwd: root, exclude: path => path.includes("node_modules")})
        .flatMap(file => [...readFileSync(root + file, "utf8").matchAll(/\bfetch\(\s*([^\n]*)/g)])
        .map(([, argument]) => {
            const path = /^["'`](?:\$\{[^}]*})?(\/[^"'`?]*)/.exec(argument)?.[1] ?? ELSEWHERE[/^\w+/.exec(argument)?.[0]]
            assert.ok(path, `write the path in the fetch, so that this test can read it: fetch(${argument}`)
            return path.replace(/\$\{[^}]*}/g, "{}")
        })

    assert.deepEqual([...new Set(calls)].sort(), [...new Set(settings.calls.map(placeholders))].sort())
})

test("every route has a page name", () => {
    const routes = [...readFileSync(`${root}admin/index.tsx`, "utf8").matchAll(/<Route path="(\/[^"]*)"/g)]
        .map(([, path]) => "/secure/admin" + path.replace(/:\w+/g, "{}"))

    assert.ok(routes.length > 0)
    const named = Object.keys(settings.page).map(placeholders)
    assert.deepEqual(routes.filter(route => !named.includes(route)), [])
})

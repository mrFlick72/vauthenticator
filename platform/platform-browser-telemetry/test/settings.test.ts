import {expect, test} from "vitest"
import {parseSettings} from "../src/settings"

const given = {collector: "https://collector.example.com", service: "management-ui", version: "0.11"}

test("without a collector telemetry is off", () => {
    expect(parseSettings(undefined)).toBeUndefined()
    expect(parseSettings("")).toBeUndefined()
    expect(parseSettings(JSON.stringify({...given, collector: ""}))).toBeUndefined()
})

test("everything is sent unless a rate says otherwise", () => {
    expect(parseSettings(JSON.stringify(given))?.samplingRate).toBe(1)
    expect(parseSettings(JSON.stringify({...given, samplingRate: 0}))?.samplingRate).toBe(0)
})

test.each([{samplingRate: 2}, {samplingRate: "0.5"}, {service: ""}, {version: ""}, {ingestKey: "a key"}, {ingestKey: 1}])("refuses %j", wrong => {
    expect(() => parseSettings(JSON.stringify({...given, ...wrong}))).toThrow()
})

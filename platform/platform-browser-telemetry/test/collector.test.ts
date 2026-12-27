import {expect, test} from "vitest"
import {collectorOf} from "../src/collector"
import {parseSettings, type TelemetrySettings} from "../src/settings"

const PAGE = "https://auth.example.com/login"
const settings = (given: object) => parseSettings(JSON.stringify({
    collector: "https://collector.example.com/", service: "management-ui", version: "0.11", ...given
})) as TelemetrySettings

test("the collector is sent the ingest key", () => {
    expect(collectorOf(settings({ingestKey: "my-key_1"}), PAGE))
        .toEqual({url: "https://collector.example.com/v1/traces", headers: {Authorization: "Bearer my-key_1"}})
})

test.each([{}, {ingestKey: ""}])("without an ingest key no header is sent: %j", given => {
    expect(collectorOf(settings(given), PAGE)).toEqual({url: "https://collector.example.com/v1/traces"})
})

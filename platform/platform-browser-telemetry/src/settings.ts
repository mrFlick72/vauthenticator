/** What a frontend tells the script, as JSON in the `data-telemetry` attribute of its script tag. */
export interface TelemetrySettings {
    /** The public base address of the collector. Empty means off. */
    collector: string
    /** The frontend's name, e.g. `vauthenticator-management-ui`. */
    service: string
    /** The release the frontend belongs to, which finds the source maps of an error's positions. */
    version: string
    /** The share of traces to send, from 0 to 1. Uncaught errors are sent whatever it is. */
    samplingRate: number
    /** The page's name, or the name of each path pattern when one document shows many pages. */
    page: string | Record<string, string>
    /** The base addresses of our servers; `/` is the one that served the page. */
    servers: string[]
    /** The path patterns the frontend calls on those servers, e.g. `/api/roles/{roleId}`. */
    calls: string[]
    /** The domain our sites share, e.g. `example.com`: turns on the visit id. Empty, the default, means off. */
    visitDomain?: string
    /** Sent with the spans, so that the collector can refuse other senders. Public: it is in the page. Empty: not sent. */
    ingestKey?: string
}

/** The settings, or `undefined` when telemetry is off. Throws on settings that cannot be right. */
export function parseSettings(json: string | undefined): TelemetrySettings | undefined {
    const given = JSON.parse(json || "{}")
    if (!given.collector) {
        return undefined
    }
    const settings: TelemetrySettings = {samplingRate: 1, servers: [], calls: [], page: {}, ...given}
    if (!settings.service || !settings.version) {
        throw new Error("service and version are required")
    }
    if (typeof settings.samplingRate !== "number" || !(settings.samplingRate >= 0 && settings.samplingRate <= 1)) {
        throw new Error("samplingRate must be a number from 0 to 1")
    }
    if (typeof (settings.ingestKey ?? "") !== "string" || !/^[A-Za-z0-9_-]*$/.test(settings.ingestKey ?? "")) {
        throw new Error("ingestKey can have only letters, digits, - and _")
    }
    return settings
}

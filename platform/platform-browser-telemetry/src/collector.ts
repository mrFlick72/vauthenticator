import type {TelemetrySettings} from "./settings"

/** Where the spans go, and the header a collector can refuse other senders by. */
export function collectorOf(settings: TelemetrySettings, pageAddress: string): { url: string, headers?: Record<string, string> } {
    const url = `${new URL(settings.collector, pageAddress).href.replace(/\/+$/, "")}/v1/traces`
    return settings.ingestKey ? {url, headers: {Authorization: `Bearer ${settings.ingestKey}`}} : {url}
}

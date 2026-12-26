import {parseSettings} from "./settings"
import {startTelemetry} from "./telemetry"

try {
    const settings = parseSettings((document.currentScript as HTMLScriptElement | null)?.dataset.telemetry)
    if (settings) {
        startTelemetry(settings)
    }
} catch (error) {
    // telemetry must never affect the page
    console.warn("telemetry is off:", error)
}

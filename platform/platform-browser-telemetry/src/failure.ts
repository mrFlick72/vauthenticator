import {UNKNOWN} from "./names"

/** What is reported of an error: never its message, which can quote a response. */
export interface Failure {
    type: string
    /** `file:line:column` of each stack frame, one per line. The release's source maps give the source lines. */
    positions: string
}

const FRAME = /(?:^\s*at |@).*?((?:https?|file):\/\/\S+?):(\d+):(\d+)\)?\s*$/
const SCRIPT_FILE = /^[\w.~-]+\.m?js$/
const MAX_FRAMES = 50

/** An error's name is free text too: only what looks like a class name, or a status code, is reported. */
export function errorType(name: unknown): string {
    return typeof name === "string" && /^([A-Za-z_$][\w$]{0,63}|\d{3})$/.test(name) ? name : UNKNOWN
}

export function failureOf(thrown: unknown): Failure {
    if (typeof thrown !== "object" || thrown === null) {
        return {type: typeof thrown, positions: ""}
    }
    const {name, message, stack} = thrown as Partial<Error>
    return {type: errorType(name), positions: positionsIn(stack, message)}
}

/** The file name of a script and nothing else of its address: code written in a page has the page's own address. */
export function scriptFile(url: unknown): string {
    const file = typeof url === "string" ? url.split(/[?#]/)[0].split("/").pop() ?? "" : ""
    return SCRIPT_FILE.test(file) ? file : UNKNOWN
}

function positionsIn(stack: unknown, message: unknown): string {
    if (typeof stack !== "string") {
        return ""
    }
    // Chrome starts the stack with the message, whose lines can look like frames
    const start = typeof message === "string" && message ? stack.indexOf(message) : -1
    const frames = start < 0 ? stack : stack.slice(start + String(message).length)
    return frames.split("\n")
        .map(line => FRAME.exec(line))
        .filter(frame => frame !== null)
        .slice(0, MAX_FRAMES)
        .map(([, url, line, column]) => `${scriptFile(url)}:${line}:${column}`)
        .join("\n")
}

import {UNKNOWN} from "./names"

/** In this order: the others also claim to be Chrome, and Chrome claims to be Safari. */
const BROWSERS: [string, RegExp][] = [
    ["Edge", /\bEdg(?:e|A|iOS)?\/(\d+)/],
    ["Opera", /\bOPR\/(\d+)/],
    ["Firefox", /\b(?:Firefox|FxiOS)\/(\d+)/],
    ["Chrome", /\b(?:Chrome|HeadlessChrome|CriOS)\/(\d+)/],
    ["Safari", /\bVersion\/(\d+)\S* .*Safari\//]
]

/** The browser's name and major version, and nothing else of the user agent: the whole of it helps to tell people apart. */
export function browserOf(userAgent: string): { name: string, version: string } {
    for (const [name, pattern] of BROWSERS) {
        const version = pattern.exec(userAgent)?.[1]
        if (version) {
            return {name, version}
        }
    }
    return {name: UNKNOWN, version: UNKNOWN}
}

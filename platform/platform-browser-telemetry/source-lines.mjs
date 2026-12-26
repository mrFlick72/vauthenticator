// Turns the code positions of an error reported from the browser into source lines, with the source maps next to this
// file: see "From code positions to source lines" in the README.
import {existsSync, readFileSync} from "node:fs"
import {SourceMap} from "node:module"

const given = process.argv.length > 2 ? process.argv.slice(2) : readFileSync(0, "utf8").split(/\s+/)
const maps = new Map()

function mapOf(file) {
    if (!maps.has(file)) {
        const path = new URL(`${file}.map`, import.meta.url)
        maps.set(file, existsSync(path) ? new SourceMap(JSON.parse(readFileSync(path, "utf8"))) : undefined)
    }
    return maps.get(file)
}

for (const position of given.filter(Boolean)) {
    const [, file, line, column] = /^([\w.~-]+):(\d+):(\d+)$/.exec(position) ?? []
    // positions count from 1, source maps from 0
    const entry = file && mapOf(file)?.findEntry(line - 1, column - 1)
    console.log(entry?.originalSource
        ? `${entry.originalSource}:${entry.originalLine + 1}:${entry.originalColumn + 1}`
        : `${position} (no source found)`)
}

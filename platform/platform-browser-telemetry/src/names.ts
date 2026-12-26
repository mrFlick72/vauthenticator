import type {TelemetrySettings} from "./settings"

export const UNKNOWN = "unknown"

/** The calls that may carry a `traceparent` (root ADR 0005): the others would fail their CORS preflight, or are not ours. */
const TRACED_PATHS = [/^\/api\//, /^\/userinfo$/, /^\/oauth2\/token$/]

interface Known {
    path: RegExp
    name: string
    placeholders: number
}

/**
 * Turns an address into a name the frontend declared, or `unknown`: our addresses can hold a ticket, an email or an
 * authorization code, so no other part of one is ever reported.
 */
export class Names {
    private readonly pages: Known[]
    private readonly calls: Known[]
    private readonly servers: URL[]

    constructor(private readonly settings: Pick<TelemetrySettings, "page" | "servers" | "calls">, documentUrl: string) {
        const pages = typeof settings.page === "string" ? {} : settings.page
        this.pages = mostExactFirst(Object.entries(pages).map(([pattern, name]) => known(pattern, name)))
        this.calls = mostExactFirst(settings.calls.map(pattern => known(pattern, pattern)))
        this.servers = settings.servers.map(server => new URL(server, documentUrl))
    }

    ofPage(path: string): string {
        return typeof this.settings.page === "string" ? this.settings.page : nameOf(path, this.pages)
    }

    ofCall(url: string): string {
        for (const path of this.pathsOnOurServers(url)) {
            const name = nameOf(path, this.calls)
            if (name !== UNKNOWN) {
                return name
            }
        }
        return UNKNOWN
    }

    carriesTraceparent(url: string): boolean {
        return this.pathsOnOurServers(url).some(path => TRACED_PATHS.some(traced => traced.test(path)))
    }

    /** The path below each of our servers the address belongs to: a server can live under a path of its host. */
    private pathsOnOurServers(url: string): string[] {
        if (!URL.canParse(url)) {
            return []
        }
        const {origin, pathname} = new URL(url)
        return this.servers
            .map(server => ({server, base: server.pathname.replace(/\/+$/, "")}))
            .filter(({server, base}) => server.origin === origin && pathname.startsWith(`${base}/`))
            .map(({base}) => pathname.slice(base.length))
    }
}

function known(pattern: string, name: string): Known {
    const parts = pattern.split(/\{[^}]*}/)
    const path = parts.map(part => part.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")).join("[^/]+")
    return {path: new RegExp(`^${path}$`), name, placeholders: parts.length - 1}
}

/** `/api/keys/rotate` is itself, not a `/api/keys/{id}`. */
function mostExactFirst(names: Known[]): Known[] {
    return names.sort((one, other) => one.placeholders - other.placeholders)
}

function nameOf(path: string, names: Known[]): string {
    return names.find(known => known.path.test(path))?.name ?? UNKNOWN
}

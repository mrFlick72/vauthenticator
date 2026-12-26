const COOKIE = "vauthenticator_visit"
const SECONDS = 30 * 60

/**
 * A random id shared by our sites through a cookie, which the browser also sends where a script cannot add a
 * header: redirects and form submissions. It lasts 30 minutes from its creation, whatever the visitor does.
 */
export class Visit {
    constructor(private readonly domain: string) {
    }

    /** `undefined` when the browser refuses the cookie: an id no other page can see would tie nothing together. */
    id(): string | undefined {
        if (!this.current()) {
            this.start()
        }
        return this.current()
    }

    private current(): string | undefined {
        return new RegExp(`(?:^|; )${COOKIE}=([0-9a-f]{32})(?:;|$)`).exec(document.cookie)?.[1]
    }

    private start(): void {
        const id = Array.from(crypto.getRandomValues(new Uint8Array(16)), byte => byte.toString(16).padStart(2, "0")).join("")
        const secure = location.protocol === "https:" ? "; Secure" : ""
        document.cookie = `${COOKIE}=${id}; Domain=${this.domain}; Path=/; Max-Age=${SECONDS}; SameSite=Lax${secure}`
    }
}

import SHA256 from 'crypto-js/sha256';
import Base64 from 'crypto-js/enc-base64';
import {applicationConfigLoader} from "../config/ConfigLoader";

export type TokenResponse = {
    id_token: string
    access_token: string
    scope: string
    token_type: string
    expires_in: number
}

const randomDataString = (): string => {
    let possible = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789';

    let text = ""
    for (let i = 0; i < 40; i++)
        text += possible.charAt(Math.floor(Math.random() * possible.length));
    return text
}

type AuthorizeType = "login" | "none"

export const getAuthorizeUrlFor = async (type: AuthorizeType, storeCodeVerifier = true): Promise<string> => {
    const nonce = randomDataString()
    const state = randomDataString()
    const codeVerifier = randomDataString()

    const base64 = Base64.stringify(SHA256(codeVerifier));
    const codeChallenge = base64.replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');

    let oauth2Config = await applicationConfigLoader()
    if (storeCodeVerifier) {
        window.sessionStorage.setItem("codeVerifier", codeVerifier);
    }
    let promptType = type;
    return `${oauth2Config.idpBaseUrl}/oauth2/authorize?response_type=code&client_id=${oauth2Config.clientApplicationId}&redirect_uri=${oauth2Config.redirectUri}&scope=${oauth2Config.scope}&state=${state}&nonce=${nonce}&code_challenge=${codeChallenge}&code_challenge_method=S256&prompt=${promptType}`
}

const isVAuthenticatorLoginUrl = (url: string, idpBaseUrl: string) => {
    if (!url) {
        return false
    }

    const idpUrl = new URL(idpBaseUrl)
    const redirectUrl = new URL(url, idpUrl.origin)

    return redirectUrl.origin === idpUrl.origin && redirectUrl.pathname === "/login"
}

/**
 * The check every admin page runs on mount. The authorization server validates the access token (signature,
 * expiry, revocation) through userinfo; a missing or rejected token is renewed from the session at once,
 * without asking: a page that has just loaded holds nothing the admin could lose. When the session has ended
 * too, the authorization server shows its login form.
 */
export const isAuthenticated = async () => {
    if (await tokensState() === "rejected") {
        await renewAccess()
    }
}

type TokensState = "accepted" | "rejected" | "unknown"

// "unknown" when the authorization server cannot tell (5xx, network failure): renewing then could loop while
// it is down, so the page loads and its api calls report the failure instead
const tokensState = async (): Promise<TokensState> => {
    const idToken = window.sessionStorage.getItem("ID_TOKEN");
    const accessToken = window.sessionStorage.getItem("ACCESS_TOKEN");
    if (!idToken || !accessToken) {
        return "rejected"
    }

    try {
        const oauth2Config = await applicationConfigLoader()
        const response = await fetch(`${oauth2Config.idpBaseUrl}/userinfo`, {
            headers: {'Authorization': `Bearer ${accessToken}`},
            mode: "cors",
        })
        if (response.ok) {
            return "accepted"
        }
        return response.status === 401 ? "rejected" : "unknown"
    } catch (e) {
        console.error("Token check failed", e)
        return "unknown"
    }
}

/**
 * Fresh tokens from the living session, without credentials, then back to this page. When the session has
 * ended too, the authorization server shows its login form instead.
 */
export const renewAccess = async () => {
    window.sessionStorage.setItem("returnTo", window.location.href);
    window.location.href = await getAuthorizeUrlFor("none")
}

/**
 * The errors an authorization request with prompt=none answers when only an interactive login can continue.
 */
export const isInteractionRequired = (error: string | null) =>
    error === "login_required" || error === "interaction_required" ||
    error === "consent_required" || error === "account_selection_required"

/**
 * Exchanges the code for the tokens; it fails when the authorization server does not give them.
 */
export const authenticate = async (code: string) => {
    let oauth2Config = await applicationConfigLoader()

    let tokenUrl = `${oauth2Config.idpBaseUrl}/oauth2/token`
    const codeVerifier = window.sessionStorage.getItem("codeVerifier")
    const requestBody = `grant_type=authorization_code&client_id=${oauth2Config.clientApplicationId}&code=${code}&redirect_uri=${oauth2Config.redirectUri}&code_verifier=${codeVerifier}`
    const response = await fetch(tokenUrl, {
        method: "POST",
        headers: {
            "Content-Type": "application/x-www-form-urlencoded",
            "Accept": "application/json",
        },
        body: requestBody,
    })
    if (!response.ok) {
        throw new Error(`The token request failed with HTTP ${response.status}`)
    }
    const tokenResponse = await response.json() as TokenResponse
    if (!tokenResponse.id_token || !tokenResponse.access_token) {
        throw new Error("The token response has no tokens")
    }
    window.sessionStorage.setItem("ID_TOKEN", tokenResponse.id_token);
    window.sessionStorage.setItem("ACCESS_TOKEN", tokenResponse.access_token);
    window.sessionStorage.removeItem("codeVerifier")
}

export const invalidateSession = () => {
    window.sessionStorage.removeItem("ID_TOKEN");
    window.sessionStorage.removeItem("ACCESS_TOKEN");
    window.sessionStorage.removeItem("SESSION_STATE");
}

export const endOfSession = async () => {
    const oauth2Config = await applicationConfigLoader()
    const returnTo = document.referrer
    const idTokenHint = window.sessionStorage.getItem("ID_TOKEN")

    invalidateSession();

    window.location.replace(encodeURI(`${oauth2Config.idpBaseUrl}/connect/logout?id_token_hint=${idTokenHint}&post_logout_redirect_uri=${returnTo}`))
}

export const checkOfSession = async (): Promise<boolean> => {
    try {
        let oauth2Config = await applicationConfigLoader()
        let authorizationUrl = await getAuthorizeUrlFor("none", false)
        let response = await fetch(authorizationUrl, {
            method: "GET",
            credentials: "include",
            redirect: "follow",
        })

        return response.ok && !isVAuthenticatorLoginUrl(response.url, oauth2Config.idpBaseUrl)
    } catch (e) {
        console.error("Session check failed", e)
        return false
    }
}


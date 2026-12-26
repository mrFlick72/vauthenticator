import React, {useEffect, useState} from 'react';
import {authenticate, getAuthorizeUrlFor, isInteractionRequired} from "./Authenticator";
import ComponentInitializer from '../utils/ComponentInitializer';
import FailurePage from "../errors/FailurePage";

const Callback = () => {
    const [failed, setFailed] = useState(false)

    const reportFailure = (error: unknown) => {
        console.error("Login failed", error)
        setFailed(true)
    }

    const authorize = (type: "login" | "none") =>
        getAuthorizeUrlFor(type)
            .then(url => {
                window.location.href = url
            })
            .catch(reportFailure)

    useEffect(() => {
        const params = new URLSearchParams(window.location.search)
        const error = params.get("error")
        // a silent renewal (prompt=none) the authorization server answers with an interaction-required error:
        // only a login can continue, and returnTo still points at the page to come back to
        if (isInteractionRequired(error)) {
            authorize("login")
            return
        }
        const code = params.get("code")
        if (!code) {
            reportFailure(error ?? "the callback has no code")
            return
        }
        const sessionState = params.get("session_state")
        if (sessionState) {
            window.sessionStorage.setItem("SESSION_STATE", sessionState)
        }
        authenticate(code)
            .then(_ => {
                // a callback reached without a page to return to, such as a renewal from a fresh tab, lands home
                window.location.href = window.sessionStorage.getItem("returnTo") ?? "/secure/admin/index"
            })
            .catch(reportFailure)
    }, [])

    if (!failed) {
        return <div></div>
    }
    // the admin asks for the retry: redirecting on a failure that lasts would loop. A living session needs no
    // credentials, and the authorization server's answer brings back here when it does
    return <FailurePage title="Login failed"
                        message="The login could not be completed."
                        actionLabel="Try again"
                        onAction={() => authorize("none")}/>
}


ComponentInitializer(<Callback/>,)

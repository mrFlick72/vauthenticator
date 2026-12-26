import React from "react";
import {Alert, AlertTitle, Button, ThemeProvider} from "@mui/material";
import Template from "./Template";
import theme from "./styles";

interface ErrorBoundaryProps {
    children: React.ReactNode
}

interface ErrorBoundaryState {
    failed: boolean
}

/**
 * Shows a message when a page crashes while rendering: without it React removes the whole page and leaves it
 * blank. The text is fixed, since reading the page's i18n messages can be what crashed. React has no hook for this,
 * hence the class.
 */
class ErrorBoundary extends React.Component<ErrorBoundaryProps, ErrorBoundaryState> {
    state: ErrorBoundaryState = {failed: false}

    static getDerivedStateFromError(): ErrorBoundaryState {
        return {failed: true}
    }

    /** React does not count a crash caught here as an error of the window, where the telemetry script listens. */
    componentDidCatch(error: unknown) {
        window.reportError(error)
    }

    render() {
        if (!this.state.failed) {
            return this.props.children
        }
        return <ThemeProvider theme={theme}>
            <Template maxWidth="sm">
                <Alert severity="error"
                       action={<Button color="inherit" size="small"
                                       onClick={() => window.location.reload()}>Reload</Button>}>
                    <AlertTitle>Something went wrong</AlertTitle>
                    This page could not be shown.
                </Alert>
            </Template>
        </ThemeProvider>
    }
}

export default ErrorBoundary

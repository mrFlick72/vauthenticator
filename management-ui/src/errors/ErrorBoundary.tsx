import React from "react";
import FailurePage from "./FailurePage";

interface ErrorBoundaryProps {
    children: React.ReactNode
}

interface ErrorBoundaryState {
    failed: boolean
}

/**
 * Shows a message when a page crashes while rendering, or when its code cannot be downloaded: without it React
 * removes the whole page and leaves it blank. React has no hook for this, hence the class.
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
        return <FailurePage title="Something went wrong"
                            message="This page could not be shown."
                            actionLabel="Reload"
                            onAction={() => window.location.reload()}/>
    }
}

export default ErrorBoundary

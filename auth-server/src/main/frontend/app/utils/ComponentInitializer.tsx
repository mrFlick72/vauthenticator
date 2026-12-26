import {createRoot} from "react-dom/client";
import React from "react";
import ErrorBoundary from "../component/ErrorBoundary";

export default (component: React.ReactElement) => {
    if (document.getElementById('app')) {
        const container = document.getElementById('app');
        if (container) {
            const root = createRoot(container); // createRoot(container!) if you use TypeScript
            root.render(<ErrorBoundary>{component}</ErrorBoundary>);
        }
    }
}
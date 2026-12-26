import {createRoot} from 'react-dom/client';
import React, {ReactElement} from "react";
import ErrorBoundary from "../errors/ErrorBoundary";

export default (component: ReactElement) => {
    let htmlElement = document.getElementById('app');
    if (htmlElement) {
        const root = createRoot(htmlElement); // createRoot(container!) if you use TypeScript
        root.render(<ErrorBoundary>{component}</ErrorBoundary>);
    }
}

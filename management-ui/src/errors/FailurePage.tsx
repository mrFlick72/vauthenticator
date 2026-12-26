import React from "react";
import {Alert, AlertTitle, Button, ThemeProvider} from "@mui/material";
import Template from "../components/Template";
import themeProvider from "../theme/ThemeProvider";

interface FailurePageProps {
    title: string
    message: string
    actionLabel: string
    onAction: () => void
}

/**
 * What the admin sees in place of a page that cannot be shown: what failed and one way to go on.
 */
const FailurePage: React.FC<FailurePageProps> = ({title, message, actionLabel, onAction}) =>
    <ThemeProvider theme={themeProvider}>
        <Template maxWidth="sm">
            <Alert severity="error"
                   action={<Button color="inherit" size="small" onClick={onAction}>{actionLabel}</Button>}>
                <AlertTitle>{title}</AlertTitle>
                {message}
            </Alert>
        </Template>
    </ThemeProvider>

export default FailurePage

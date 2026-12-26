var path = require('path');
const {SourceMapDevToolPlugin} = require('webpack');

// the Default Pages ship in the jar: Maven runs this build, and the bundles land on the classpath under
// pages/default, where tenant setup reads them from
const BUID_DIR = path.resolve(__dirname, "../../../target/classes/pages/default");

// the maps that turn a telemetry record's code positions into source lines: published with the release, never shipped,
// so they are written out of the classpath, in target/source-maps, and the bundles do not name them (root docs/adr/0005)
const sourceMaps = new SourceMapDevToolPlugin({
    filename: '../../../source-maps/[file].map',
    append: false
});

module.exports = {
    entry: {
        "default_error": path.resolve(__dirname, './app/errors/DefaultGenericErrorPage.tsx'),
        "404_error": path.resolve(__dirname, './app/errors/DefaultGenericErrorPage.tsx'),
        "400_error": path.resolve(__dirname, './app/errors/DefaultGenericErrorPage.tsx'),
        "500_error": path.resolve(__dirname, './app/errors/DefaultGenericErrorPage.tsx'),
        login: path.resolve(__dirname, './app/login/LoginPage.tsx'),
        mfa: path.resolve(__dirname, './app/mfa/index.tsx'),
        changePassword: path.resolve(__dirname, './app/change-password/index.tsx'),
        signup: path.resolve(__dirname, './app/signup/SignUpPage.tsx'),
        successfulSignUp: path.resolve(__dirname, './app/signup/SuccessfulSignUpPage.tsx'),
        successfulMailVerify: path.resolve(__dirname, './app/email-verify/SuccessfulEMailVerifyPage.tsx'),
        resetPasswordChallengeSender: path.resolve(__dirname, './app/reset-password/ResetPasswordChallengeSenderPage.tsx'),
        successfulResetPasswordMailChallenge: path.resolve(__dirname, './app/reset-password/SuccessfulResetPasswordEMailChallengePage.tsx'),
        resetPassword: path.resolve(__dirname, './app/reset-password/ResetPasswordPage.tsx'),
        successfulPasswordReset: path.resolve(__dirname, './app/reset-password/SuccessfulPasswordReset.tsx')
    },
    resolve: {
        extensions: ['.tsx', '.ts', ".js", ".jsx"]
    },
    plugins: process.env.NODE_ENV === 'production' ? [sourceMaps] : [],
    module: {
        rules: [
            {
                test: /\.css$/,
                use: ['style-loader', 'css-loader']
            },
            {
                test: /\.tsx?$/,
                use: ['babel-loader'],
                exclude: /node_modules$/,
            }
        ]
    },
    output: {
        filename: '[name]_bundle.js',
        path: BUID_DIR
    }
};
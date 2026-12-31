// Lets `node --test` import the app's TypeScript as it is written: imports without extension, and enums.
import {transformSync} from "@babel/core"
import {existsSync, readFileSync} from "node:fs"
import {registerHooks} from "node:module"

registerHooks({
    resolve(specifier, context, nextResolve) {
        if (specifier.startsWith(".")) {
            const found = [".ts", ".tsx"]
                .map(extension => new URL(specifier + extension, context.parentURL))
                .find(url => existsSync(url))
            if (found) {
                return {url: found.href, shortCircuit: true}
            }
        }
        return nextResolve(specifier, context)
    },
    load(url, context, nextLoad) {
        if (!/\.tsx?$/.test(url)) {
            return nextLoad(url, context)
        }
        const {code} = transformSync(readFileSync(new URL(url), "utf8"), {
            filename: new URL(url).pathname,
            babelrc: false,
            configFile: false,
            presets: [["@babel/preset-typescript", {onlyRemoveTypeImports: false}]],
        })
        return {format: "module", source: code, shortCircuit: true}
    },
})

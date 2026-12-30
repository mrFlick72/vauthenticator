package com.vauthenticator.identity.support

object JsonUtils {

    fun prettifyInOneLineJsonFrom(absoluteFilePath: String) =
        FileUtils.loadAllLinesFileFor(absoluteFilePath)
            .joinToString("") {
                it.replace(": ", ":")
                    .replace(", ", ",")
                    .trim()
            }
}

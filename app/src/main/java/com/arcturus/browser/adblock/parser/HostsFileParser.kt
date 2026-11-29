package com.arcturus.browser.adblock.parser

import com.arcturus.browser.database.adblock.Host
import com.arcturus.browser.extensions.inlineReplace
import com.arcturus.browser.extensions.inlineReplaceChar
import com.arcturus.browser.extensions.inlineTrim
import com.arcturus.browser.extensions.substringToBuilder
import com.arcturus.browser.log.Logger
import java.io.InputStreamReader
import javax.inject.Inject

/**
 * A single threaded parser for a hosts file.
 */
class HostsFileParser @Inject constructor(
    private val logger: Logger
) {

    private val lineBuilder = StringBuilder()

    /**
     * Parse the lines of the [input] from a hosts file and return the list of [String] domains held
     * in that file.
     */
    fun parseInput(input: InputStreamReader): List<Host> {
        val time = System.currentTimeMillis()

        val domains = ArrayList<Host>(100)

        input.use { inputStreamReader ->
            inputStreamReader.forEachLine {
                parseLine(it, domains)
            }
        }

        logger.log(TAG, "Parsed ad list in: ${(System.currentTimeMillis() - time)} ms")

        return domains
    }

    /**
     * Parse a [line] from a hosts file and populate the [parsedList] with the extracted hosts.
     */
    private fun parseLine(line: String, parsedList: MutableList<Host>) {
        lineBuilder.setLength(0)
        lineBuilder.append(line)
        if (lineBuilder.isNotEmpty() && lineBuilder[0] != COMMENT_CHAR) {
            lineBuilder.inlineReplace(LOCAL_IP_V4, EMPTY)
            lineBuilder.inlineReplace(LOCAL_IP_V4_ALT, EMPTY)
            lineBuilder.inlineReplace(LOCAL_IP_V6, EMPTY)
            lineBuilder.inlineReplace(LOCAL_BROADCAST, EMPTY)
            lineBuilder.inlineReplaceChar(TAB_CHAR, SPACE_CHAR)

            val comment = lineBuilder.indexOf(COMMENT_CHAR)
            if (comment > 0) {
                lineBuilder.setLength(comment)
            } else if (comment == 0) {
                return
            }

            lineBuilder.inlineTrim()

            if (lineBuilder.isNotEmpty() && !isNonRoutable(lineBuilder)) {
                while (lineBuilder.contains(SPACE_CHAR)) {
                    val space = lineBuilder.indexOf(SPACE_CHAR)
                    val partial = lineBuilder.substringToBuilder(0, space)
                    partial.inlineTrim()

                    val partialLine = partial.toString()

                    // Skip non-routable leftovers such as bare localhost entries
                    // that can trail link-local lines.
                    if (partialLine.isNotEmpty() && !isNonRoutable(partial)) {
                        // Add string to list
                        parsedList.add(Host(partialLine))
                    }
                    lineBuilder.inlineReplace(partialLine, EMPTY)
                    lineBuilder.inlineTrim()
                }
                if (lineBuilder.isNotEmpty() && !isNonRoutable(lineBuilder)) {
                    // Add string to list.
                    parsedList.add(Host(lineBuilder.toString()))
                }
            }
        }
    }

    /**
     * Returns true for hostnames that are never real remote ad/tracking hosts:
     * loopback aliases and other non-routable local names. Blocking these would
     * either be dead weight in the filter or, in the case of localhost, risk
     * breaking local navigations.
     */
    private fun isNonRoutable(host: StringBuilder): Boolean =
        host.contentEquals(LOCALHOST) ||
            host.contentEquals(LOCALHOST_LOCALDOMAIN) ||
            host.contentEquals(BROADCASTHOST) ||
            host.contentEquals(LOCAL_NAME) ||
            host.contains(COLON_CHAR) ||
            host.contains(PERCENT_CHAR)

    companion object {
        private const val TAG = "HostsFileParser"

        private const val LOCAL_IP_V4 = "127.0.0.1"
        private const val LOCAL_IP_V4_ALT = "0.0.0.0"
        private const val LOCAL_IP_V6 = "::1"
        private const val LOCAL_BROADCAST = "255.255.255.255"
        private const val LOCALHOST = "localhost"
        private const val LOCALHOST_LOCALDOMAIN = "localhost.localdomain"
        private const val BROADCASTHOST = "broadcasthost"
        private const val LOCAL_NAME = "local"
        private const val COLON_CHAR = ':'
        private const val PERCENT_CHAR = '%'
        private const val COMMENT_CHAR = '#'
        private const val TAB_CHAR = '\t'
        private const val SPACE_CHAR = ' '
        private const val EMPTY = ""
    }
}

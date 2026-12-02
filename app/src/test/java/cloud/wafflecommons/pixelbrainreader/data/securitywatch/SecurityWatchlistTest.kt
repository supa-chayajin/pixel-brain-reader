package cloud.wafflecommons.pixelbrainreader.data.securitywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SecurityWatchlistTest {

    @Test
    fun `a line is an ecosystem, a name and an optional version`() {
        assertEquals(WatchedPackage("PyPI", "example-lib"), SecurityWatchlist.entry("PyPI: example-lib"))
        assertEquals(WatchedPackage("npm", "@example/tool", "2.0.1"), SecurityWatchlist.entry("npm: @example/tool 2.0.1"))
        // A Maven name holds a colon: the ecosystem ends at the first colon followed by a space.
        assertEquals(
            WatchedPackage("Maven", "org.example:widget", "1.4.2"),
            SecurityWatchlist.entry("Maven: org.example:widget 1.4.2")
        )
        // An ecosystem with a release keeps its own colon.
        assertEquals(WatchedPackage("Ecosystem:12", "libexample"), SecurityWatchlist.entry("Ecosystem:12: libexample"))
        // A list marker, backticks and extra spaces are fine.
        assertEquals(WatchedPackage("Go", "example.org/module", "v1.2.0"), SecurityWatchlist.entry("- `Go: example.org/module   v1.2.0`"))
    }

    @Test
    fun `a line that can't be read is null`() {
        assertNull(SecurityWatchlist.entry("example-lib"))
        assertNull(SecurityWatchlist.entry(": example-lib"))
        assertNull(SecurityWatchlist.entry("PyPI:example-lib"))
        assertNull(SecurityWatchlist.entry("PyPI: "))
        // Prose has more than a name and a version.
        assertNull(SecurityWatchlist.entry("Note: these are the packages we ship"))
        // Nothing Markdown or HTML acts on, in a name or a version.
        assertNull(SecurityWatchlist.entry("npm: <script>"))
        assertNull(SecurityWatchlist.entry("npm: tool [1.0]"))
        assertNull(SecurityWatchlist.entry("npm: #tag"))
        assertNull(SecurityWatchlist.entry("Bad|ecosystem: tool"))
    }

    @Test
    fun `the note's explanation is skipped, unreadable lines are counted, duplicates asked once`() {
        val text = """
            ---
            title: "Security watch list"
            tags: []
            ---
            # Security watch list
            > One package per line: `ecosystem: name`, then a version.
            <!--
            npm: commented-out
            -->
            ```
            PyPI: in-a-fence
            ```
            PyPI: example-lib
            npm: @example/tool 2.0.1
            this line is not a package
            PyPI: example-lib
            Maven: org.example:widget 1.4.2
        """.trimIndent()

        val watchlist = SecurityWatchlist.parse(text)

        assertEquals(
            listOf(
                WatchedPackage("PyPI", "example-lib"),
                WatchedPackage("npm", "@example/tool", "2.0.1"),
                WatchedPackage("Maven", "org.example:widget", "1.4.2")
            ),
            watchlist.packages
        )
        assertEquals(1, watchlist.unreadable)
        assertEquals(0, watchlist.overLimit)
    }

    @Test
    fun `packages past the limit are counted, not asked about`() {
        val text = (1..SecurityWatchlist.MAX_PACKAGES + 3).joinToString("\n") { "npm: example-$it" }

        val watchlist = SecurityWatchlist.parse(text)

        assertEquals(SecurityWatchlist.MAX_PACKAGES, watchlist.packages.size)
        assertEquals(3, watchlist.overLimit)
    }

    @Test
    fun `an empty note has no package`() {
        assertEquals(Watchlist(emptyList()), SecurityWatchlist.parse(""))
        assertEquals(Watchlist(emptyList()), SecurityWatchlist.parse("# Security watch list\n\n> The format.\n"))
    }
}

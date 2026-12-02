package cloud.wafflecommons.pixelbrainreader.data.securitywatch

import cloud.wafflecommons.pixelbrainreader.data.ai.RunBudget
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class OsvClientTest {

    private val tool = WatchedPackage("npm", "@example/tool", "2.0.1")

    /** Answers each call with the next of [answers]; records the bodies sent. */
    private class FakeTransport(private val answers: List<() -> OsvHttpResponse>) : OsvTransport {
        val sent = mutableListOf<String>()
        val urls = mutableListOf<String>()

        override suspend fun post(url: String, json: String): OsvHttpResponse {
            urls += url
            sent += json
            return answers[sent.size - 1]()
        }
    }

    private fun ok(body: String) = { OsvHttpResponse(200, body) }

    private fun vuln(id: String, published: String) = """{"id":"$id","summary":"About $id","published":"$published"}"""

    @Test
    fun `the pages are followed, each advisory once, the newest first`() = runTest {
        val transport = FakeTransport(
            listOf(
                ok("""{"vulns":[${vuln("GHSA-aaaa-0000-0001", "2026-01-10T00:00:00Z")}],"next_page_token":"p2"}"""),
                ok("""{"vulns":[${vuln("GHSA-aaaa-0000-0002", "2026-06-10T00:00:00Z")},${vuln("GHSA-aaaa-0000-0001", "2026-01-10T00:00:00Z")}]}""")
            )
        )

        val result = OsvClient(transport).query(tool) as PackageResult.Found

        assertEquals(listOf("GHSA-aaaa-0000-0002", "GHSA-aaaa-0000-0001"), result.advisories.map { it.id })
        assertFalse(result.truncated)
        assertEquals(2, transport.sent.size)
        assertTrue(transport.urls.all { it == "https://api.osv.dev/v1/query" })
        val second = Json.parseToJsonElement(transport.sent[1]).jsonObject
        assertEquals("p2", second["page_token"]!!.jsonPrimitive.content)
        assertEquals("2.0.1", second["version"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a package without advisories is found with none`() = runTest {
        val result = OsvClient(FakeTransport(listOf(ok("{}")))).query(tool)
        assertEquals(PackageResult.Found(tool, emptyList()), result)
    }

    @Test
    fun `no network, a 429 or a 5xx is worth another try`() = runTest {
        assertEquals(PackageResult.Failed(tool, transient = true), OsvClient(FakeTransport(listOf({ throw IOException("offline") }))).query(tool))
        assertEquals(PackageResult.Failed(tool, transient = true), OsvClient(FakeTransport(listOf({ OsvHttpResponse(429, "") }))).query(tool))
        assertEquals(PackageResult.Failed(tool, transient = true), OsvClient(FakeTransport(listOf({ OsvHttpResponse(503, "") }))).query(tool))
    }

    @Test
    fun `a refusal, a moved answer, one too large or one that isn't JSON is not`() = runTest {
        assertEquals(PackageResult.Failed(tool, transient = false), OsvClient(FakeTransport(listOf({ OsvHttpResponse(400, "{}") }))).query(tool))
        assertEquals(PackageResult.Failed(tool, transient = false), OsvClient(FakeTransport(listOf({ OsvHttpResponse(302, "") }))).query(tool))
        assertEquals(PackageResult.Failed(tool, transient = false), OsvClient(FakeTransport(listOf({ OsvHttpResponse(200, null) }))).query(tool))
        assertEquals(PackageResult.Failed(tool, transient = false), OsvClient(FakeTransport(listOf(ok("<html>busy</html>")))).query(tool))
        assertEquals(PackageResult.Failed(tool, transient = false), OsvClient(FakeTransport(listOf(ok("[1, 2]")))).query(tool))
    }

    @Test
    fun `the pages stop at the limit and say so`() = runTest {
        val pages = (1..OsvAdvisories.MAX_PAGES + 5).map { n ->
            ok("""{"vulns":[${vuln("CVE-2026-$n", "2026-01-01T00:00:00Z")}],"next_page_token":"p${n + 1}"}""")
        }
        val transport = FakeTransport(pages)

        val result = OsvClient(transport).query(tool) as PackageResult.Found

        assertEquals(OsvAdvisories.MAX_PAGES, transport.sent.size)
        assertEquals(OsvAdvisories.MAX_PAGES, result.advisories.size)
        assertTrue(result.truncated)
    }

    @Test
    fun `a page token already asked for ends the answer, complete`() = runTest {
        val same = ok("""{"vulns":[${vuln("CVE-2026-1", "2026-01-01T00:00:00Z")}],"next_page_token":"again"}""")
        val transport = FakeTransport(List(OsvAdvisories.MAX_PAGES) { same })

        val result = OsvClient(transport).query(tool) as PackageResult.Found

        assertEquals(2, transport.sent.size)
        assertEquals(listOf("CVE-2026-1"), result.advisories.map { it.id })
        assertFalse(result.truncated)
    }

    @Test
    fun `a page asked past the run's time drops the package's answer, worth another try`() = runTest {
        var clock = 0L
        val transport = FakeTransport(
            listOf(
                {
                    clock += 8 * 60_000L
                    OsvHttpResponse(200, """{"vulns":[${vuln("CVE-2026-1", "2026-01-01T00:00:00Z")}],"next_page_token":"p2"}""")
                },
                ok("{}")
            )
        )

        val result = OsvClient(transport).query(tool, RunBudget(7 * 60_000L) { clock })

        assertEquals(PackageResult.Failed(tool, transient = true), result)
        assertEquals(1, transport.sent.size)
    }

    @Test
    fun `an advisory whose id can't be checked is counted, not listed`() = runTest {
        val result = OsvClient(FakeTransport(listOf(ok("""{"vulns":[{"id":"bad id"},${vuln("GHSA-aaaa-0000-0003", "2026-02-01T00:00:00Z")}]}""")))).query(tool)
            as PackageResult.Found

        assertEquals(listOf("GHSA-aaaa-0000-0003"), result.advisories.map { it.id })
        assertEquals(1, result.skipped)
    }
}

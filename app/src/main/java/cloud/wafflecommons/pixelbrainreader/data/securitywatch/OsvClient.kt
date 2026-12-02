package cloud.wafflecommons.pixelbrainreader.data.securitywatch

import cloud.wafflecommons.pixelbrainreader.data.ai.RunBudget
import cloud.wafflecommons.pixelbrainreader.data.privacy.NetPurpose
import cloud.wafflecommons.pixelbrainreader.data.privacy.PrivacyLedger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** An answer from osv.dev: its status and its text; a null [body] when it was larger than the client reads. */
class OsvHttpResponse(val code: Int, val body: String?)

/** How the security watch reaches osv.dev (13.6, WM1); faked in tests. */
interface OsvTransport {
    suspend fun post(url: String, json: String): OsvHttpResponse
}

/**
 * A client of its own (13.6, WM1): no logging interceptor, no redirect followed (an answer that
 * moves is no answer), every call in the privacy ledger under [NetPurpose.SECURITY_WATCH], and an
 * answer read up to [MAX_BYTES] only.
 */
class OkHttpOsvTransport : OsvTransport {

    private val client = OkHttpClient.Builder()
        .eventListenerFactory(PrivacyLedger.events(NetPurpose.SECURITY_WATCH))
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    override suspend fun post(url: String, json: String): OsvHttpResponse = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .post(json.toRequestBody(JSON))
            .build()
        client.newCall(request).execute().use { response ->
            val source = response.body?.source() ?: return@use OsvHttpResponse(response.code, "")
            if (source.request(MAX_BYTES + 1)) OsvHttpResponse(response.code, null) else OsvHttpResponse(response.code, source.readUtf8())
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()

        /** One page of advisories, details and version lists included, stays well under it. */
        const val MAX_BYTES = 12L * 1024 * 1024
    }
}

/**
 * osv.dev's query API, one package at a time (13.6, WM1): its pages followed up to
 * [OsvAdvisories.MAX_PAGES], each advisory made safe ([OsvAdvisories.advisory]), the newest first.
 * No network, a timeout, a 429 or a 5xx is a [PackageResult.Failed] worth another try; any other
 * refusal, an answer too large or one that isn't osv.dev's JSON is not.
 */
class OsvClient(private val transport: OsvTransport) {

    /**
     * [budget]: the run's time, checked before each page after the first; spent, the package is a
     * [PackageResult.Failed] worth another try (a partial answer is never kept, as when a later page fails).
     */
    suspend fun query(pkg: WatchedPackage, budget: RunBudget? = null): PackageResult {
        val advisories = LinkedHashMap<String, Advisory>()
        var skipped = 0
        var token: String? = null
        val sent = HashSet<String>()
        var pages = 0
        while (true) {
            if (pages > 0 && budget?.exhausted() == true) return PackageResult.Failed(pkg, transient = true)
            val response = try {
                transport.post(OsvAdvisories.QUERY_URL, OsvAdvisories.body(pkg, token))
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                return PackageResult.Failed(pkg, transient = true)
            }
            if (response.code == 429 || response.code >= 500) return PackageResult.Failed(pkg, transient = true)
            val body = response.body
            if (response.code !in 200..299 || body == null) return PackageResult.Failed(pkg, transient = false)
            val page = try {
                OsvAdvisories.page(body)
            } catch (e: IllegalArgumentException) {
                // kotlinx.serialization's errors are IllegalArgumentExceptions: not osv.dev's JSON.
                return PackageResult.Failed(pkg, transient = false)
            }
            page.vulns.forEach { vuln ->
                val advisory = OsvAdvisories.advisory(vuln, pkg)
                if (advisory == null) skipped++ else advisories.putIfAbsent(advisory.id, advisory)
            }
            pages++
            val next = page.nextPageToken ?: break
            // A page that names one already asked for has nothing new: the answer is complete.
            if (!sent.add(next)) break
            token = next
            if (pages >= OsvAdvisories.MAX_PAGES) return found(pkg, advisories.values, skipped, truncated = true)
        }
        return found(pkg, advisories.values, skipped, truncated = false)
    }

    private fun found(pkg: WatchedPackage, advisories: Collection<Advisory>, skipped: Int, truncated: Boolean) =
        PackageResult.Found(
            pkg,
            advisories.sortedWith(compareByDescending<Advisory> { it.published }.thenBy { it.id }),
            skipped,
            truncated
        )
}

package cloud.wafflecommons.pixelbrainreader.data.repository

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterSlotEntry
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWordEntry
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWordSave
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWordsFile
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Pins the mood-tag file contract (`10_Journal/data/config/mood_tags.json`): icons are written NEXT
 * TO the unchanged tag list, so an app version from before icons still reads the list — and with no
 * icon picked the file is byte-for-byte the old shape.
 */
class MoodTagRepositoryTest {

    private var stored: String? = null
    private var storedWords: String? = null
    private val fileRepository: FileRepository = mockk {
        coEvery { readFile(MoodTagRepository.TAGS_PATH) } answers { stored }
        coEvery { saveFileLocally(MoodTagRepository.TAGS_PATH, any()) } answers { stored = secondArg() }
        coEvery { readFile(MoodTagRepository.WORDS_PATH) } answers { storedWords }
        coEvery { saveFileLocally(MoodTagRepository.WORDS_PATH, any()) } answers { storedWords = secondArg() }
    }
    private val pushScheduler: VaultPushScheduler = mockk(relaxed = true)
    private val repository = MoodTagRepository(fileRepository, pushScheduler)

    /** The reader of an app version from before icons: the same lenient decoder, no icons field. */
    @Serializable
    private data class PreIconsDto(val tags: List<String> = emptyList())
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Before
    fun setup() {
        mockkStatic(android.util.Log::class)
        every { android.util.Log.w(any(), any<String>(), any()) } returns 0
        every { android.util.Log.e(any(), any(), any()) } returns 0
        every { android.util.Log.w(any(), any<String>()) } returns 0
        every { android.util.Log.e(any(), any<String>()) } returns 0
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
        unmockkStatic(android.util.Log::class)
    }

    @Test
    fun `a list saved before icons existed reads with default icons`() = runTest {
        stored = """{ "tags": [ "Gaming", "Coding" ] }"""

        repository.ensureLoaded()

        assertEquals(listOf(MoodTag("Gaming"), MoodTag("Coding")), repository.tags.value)
    }

    @Test
    fun `a picked icon is written next to the unchanged tag list`() = runTest {
        stored = """{ "tags": [ "Gaming", "Coding" ] }"""

        repository.setIcon("Gaming", "piano")

        assertEquals(listOf(MoodTag("Gaming", "piano"), MoodTag("Coding")), repository.tags.value)
        val file = json.parseToJsonElement(stored!!).jsonObject
        assertEquals(setOf("tags", "icons"), file.keys)
        assertEquals(mapOf("Gaming" to "piano"), json.decodeFromString<Map<String, String>>(file.getValue("icons").toString()))
        // An older version still reads the same list (it ignores the icons).
        assertEquals(listOf("Gaming", "Coding"), json.decodeFromString<PreIconsDto>(stored!!).tags)
        verify { pushScheduler.requestPush() }
    }

    @Test
    fun `without any icon the file keeps the old shape`() = runTest {
        stored = """{ "tags": [ "Gaming" ] }"""

        repository.addTag("Reading")

        assertEquals(setOf("tags"), json.parseToJsonElement(stored!!).jsonObject.keys)
        assertEquals(listOf("Gaming", "Reading"), json.decodeFromString<PreIconsDto>(stored!!).tags)
    }

    @Test
    fun `a new tag can come with its icon`() = runTest {
        stored = """{ "tags": [ "Gaming" ] }"""

        repository.addTag("  Reading ", "menu_book")
        repository.addTag("reading", "piano") // same tag, other case: ignored

        assertEquals(listOf(MoodTag("Gaming"), MoodTag("Reading", "menu_book")), repository.tags.value)
    }

    @Test
    fun `an icon moves with its tag and leaves with it`() = runTest {
        stored = """{ "tags": [ "Gaming", "Coding", "Solo" ], "icons": { "Gaming": "piano", "Solo": "pets" } }"""

        repository.moveTag(0, 2)
        assertEquals(
            listOf(MoodTag("Coding"), MoodTag("Solo", "pets"), MoodTag("Gaming", "piano")),
            repository.tags.value
        )
        // The icons follow the tag order in the file too.
        assertTrue(stored!!.indexOf("\"Solo\": \"pets\"") < stored!!.indexOf("\"Gaming\": \"piano\""))

        repository.removeTag("Gaming")
        assertEquals(listOf(MoodTag("Coding"), MoodTag("Solo", "pets")), repository.tags.value)
        assertFalse(stored!!.contains("piano"))
    }

    @Test
    fun `null brings the default icon back`() = runTest {
        stored = """{ "tags": [ "Gaming" ], "icons": { "Gaming": "piano" } }"""

        repository.setIcon("Gaming", null)

        assertEquals(listOf(MoodTag("Gaming")), repository.tags.value)
        assertEquals(setOf("tags"), json.parseToJsonElement(stored!!).jsonObject.keys)
    }

    @Test
    fun `an icon this version doesn't know survives an edit`() = runTest {
        stored = """{ "tags": [ "Gaming" ], "icons": { "Gaming": "an_icon_from_a_newer_version" } }"""

        repository.addTag("Coding")

        assertEquals("an_icon_from_a_newer_version", repository.tags.value.first().icon)
        assertTrue(stored!!.contains("an_icon_from_a_newer_version"))
    }

    @Test
    fun `picking the icon a tag already has writes nothing`() = runTest {
        stored = """{ "tags": [ "Gaming" ], "icons": { "Gaming": "piano" } }"""

        repository.setIcon("Gaming", "piano")

        coVerify(exactly = 0) { fileRepository.saveFileLocally(any(), any()) }
        verify(exactly = 0) { pushScheduler.requestPush() }
    }

    @Test
    fun `a read-only device changes nothing, not even the list on screen`() = runTest {
        stored = """{ "tags": [ "Gaming" ] }"""
        repository.ensureLoaded()
        VaultWriteGate.readOnly = true

        repository.addTag("Reading")
        repository.setIcon("Gaming", "piano")
        repository.moveTag(0, 0)
        repository.removeTag("Gaming")

        assertEquals(listOf(MoodTag("Gaming")), repository.tags.value)
        coVerify(exactly = 0) { fileRepository.saveFileLocally(any(), any()) }
        verify(exactly = 0) { pushScheduler.requestPush() }
    }

    @Test
    fun `no file yet offers the seed tags and writes nothing`() = runTest {
        stored = null

        repository.ensureLoaded()

        assertEquals(MoodTagRepository.DEFAULT_TAGS, repository.tags.value.map { it.name })
        assertTrue(repository.tags.value.all { it.icon == null })
        assertNull(stored)
    }

    @Test
    fun `a chosen category is written next to the unchanged tag list`() = runTest {
        stored = """{ "tags": [ "Gaming", "Kid" ], "icons": { "Kid": "child_care" } }"""

        repository.setCategory("Kid", MoodTagCategory.PEOPLE.key)

        assertEquals(listOf(MoodTag("Gaming"), MoodTag("Kid", "child_care", "people")), repository.tags.value)
        val file = json.parseToJsonElement(stored!!).jsonObject
        assertEquals(setOf("tags", "icons", "categories"), file.keys)
        assertEquals(mapOf("Kid" to "people"), json.decodeFromString<Map<String, String>>(file.getValue("categories").toString()))
        // An older version still reads the same list (it ignores the categories).
        assertEquals(listOf("Gaming", "Kid"), json.decodeFromString<PreIconsDto>(stored!!).tags)
        verify { pushScheduler.requestPush() }
    }

    @Test
    fun `a new tag comes with its category, and leaves with it`() = runTest {
        stored = """{ "tags": [ "Gaming" ] }"""

        repository.addTag("Beach", "beach_access", MoodTagCategory.PLACES.key)
        assertEquals(MoodTag("Beach", "beach_access", "places"), repository.tags.value.last())

        repository.removeTag("Beach")
        assertEquals(setOf("tags"), json.parseToJsonElement(stored!!).jsonObject.keys)
    }

    @Test
    fun `a category this version doesn't know survives an edit`() = runTest {
        stored = """{ "tags": [ "Gaming", "Rain" ], "categories": { "Rain": "weather" } }"""

        repository.setIcon("Gaming", "piano")

        assertEquals(MoodTag("Rain", category = "weather"), repository.tags.value.last())
        assertTrue(stored!!.contains("\"Rain\": \"weather\""))
    }

    @Test
    fun `null brings back the guess, and the file loses the entry`() = runTest {
        stored = """{ "tags": [ "Chilling" ], "categories": { "Chilling": "activities" } }"""

        repository.setCategory("Chilling", null)

        assertNull(repository.tags.value.single().category)
        assertEquals(setOf("tags"), json.parseToJsonElement(stored!!).jsonObject.keys)
    }

    // --- The mapping of old names (13.5, MD13) ---

    @Test
    fun `aliases are written next to the unchanged tag list and an older reader still reads it`() = runTest {
        stored = """{ "tags": [ "Baking", "Library" ], "icons": { "Baking": "cake" } }"""

        assertEquals(MoodTagEdit.SAVED, repository.mapOldName("Bakery", "Baking"))

        val file = json.parseToJsonElement(stored!!).jsonObject
        assertEquals(setOf("tags", "icons", "aliases"), file.keys)
        assertEquals(mapOf("Bakery" to "Baking"), json.decodeFromString<Map<String, String>>(file.getValue("aliases").toString()))
        // An older version still reads the same list (it ignores the aliases).
        assertEquals(listOf("Baking", "Library"), json.decodeFromString<PreIconsDto>(stored!!).tags)
        assertEquals(mapOf("Bakery" to "Baking"), repository.aliases.value)
        assertEquals("Baking", repository.book().resolve("Bakery"))
        verify { pushScheduler.requestPush() }
    }

    @Test
    fun `a file without aliases reads as no mapping`() = runTest {
        stored = """{ "tags": [ "Baking", "Library" ] }"""

        repository.ensureLoaded()

        assertEquals(emptyMap<String, String>(), repository.aliases.value)
        assertEquals("Bakery", repository.book().resolve("Bakery"))
        assertTrue(repository.book().isOldName("Bakery"))
    }

    @Test
    fun `a rename writes one file and requests a push`() = runTest {
        stored = """{ "tags": [ "Bakery", "Choir" ], "categories": { "Bakery": "activities" } }"""

        assertEquals(MoodTagEdit.SAVED, repository.rename("Bakery", "Baking", shownIconKey = "cake"))

        coVerify(exactly = 1) { fileRepository.saveFileLocally(MoodTagRepository.TAGS_PATH, any()) }
        verify(exactly = 1) { pushScheduler.requestPush() }
        assertEquals(listOf(MoodTag("Baking", "cake", "activities"), MoodTag("Choir")), repository.tags.value)
        assertEquals(mapOf("Bakery" to "Baking"), repository.aliases.value)
        assertEquals(setOf("tags", "icons", "categories", "aliases"), json.parseToJsonElement(stored!!).jsonObject.keys)
        // The same name again is no change; another tag's name is refused: neither writes.
        assertEquals(MoodTagEdit.UNCHANGED, repository.rename("Baking", "Baking", "cake"))
        assertEquals(MoodTagEdit.REFUSED, repository.rename("Baking", "choir", "cake"))
        coVerify(exactly = 1) { fileRepository.saveFileLocally(any(), any()) }
    }

    @Test
    fun `a rename before any load renames the saved list, never the defaults`() = runTest {
        stored = """{ "tags": [ "Bakery", "Seaside" ] }"""

        repository.rename("Bakery", "Baking", shownIconKey = null)

        assertEquals(listOf("Baking", "Seaside"), json.decodeFromString<PreIconsDto>(stored!!).tags)
        assertEquals(listOf(MoodTag("Baking"), MoodTag("Seaside")), repository.tags.value)
    }

    @Test
    fun `an edit starts from the file as it is now, not the list read before a sync`() = runTest {
        stored = """{ "tags": [ "Baking" ] }"""
        repository.ensureLoaded()
        // A sync brings a tag and a mapping made on another device; no reload has run since.
        stored = """{ "tags": [ "Baking", "Seaside" ], "aliases": { "Bakery": "Baking" } }"""

        repository.addTag("Choir")

        assertEquals(listOf("Baking", "Seaside", "Choir"), json.decodeFromString<PreIconsDto>(stored!!).tags)
        assertEquals(mapOf("Bakery" to "Baking"), repository.aliases.value)
        assertTrue(stored!!.contains("\"Bakery\": \"Baking\""))
    }

    @Test
    fun `an unreadable file is moved aside before an edit writes, and an edit that can't move it writes nothing`() = runTest {
        stored = "{ not json"
        every { fileRepository.moveAsideCorrupt(MoodTagRepository.TAGS_PATH) } returnsMany listOf(File("mood_tags.json.corrupt-1"), null)

        repository.addTag("Choir")

        coVerifyOrder {
            fileRepository.moveAsideCorrupt(MoodTagRepository.TAGS_PATH)
            fileRepository.saveFileLocally(MoodTagRepository.TAGS_PATH, any())
        }
        assertTrue(json.decodeFromString<PreIconsDto>(stored!!).tags.contains("Choir"))

        // Unreadable again, and this time it can't be moved: nothing is written over it.
        stored = "{ not json"
        repository.addTag("Seaside")

        assertEquals("{ not json", stored)
        coVerify(exactly = 1) { fileRepository.saveFileLocally(any(), any()) }
        verify(exactly = 2) { fileRepository.moveAsideCorrupt(MoodTagRepository.TAGS_PATH) }
    }

    @Test
    fun `a merge, a map and a bring back each write the file`() = runTest {
        stored = """{ "tags": [ "Baking", "Choir", "Library" ], "icons": { "Choir": "mic" } }"""

        assertEquals(MoodTagEdit.SAVED, repository.merge("Choir", "Baking"))
        assertEquals(listOf("Baking", "Library"), repository.tags.value.map { it.name })
        assertEquals(MoodTagEdit.SAVED, repository.mapOldName("Old library", "Library"))
        assertEquals(MoodTagEdit.SAVED, repository.bringBack("Old library", MoodTagCategory.PLACES.key))
        assertEquals(MoodTag("Old library", category = "places"), repository.tags.value.last())
        assertEquals(mapOf("Choir" to "Baking"), repository.aliases.value)
        assertFalse(stored!!.contains("mic"))
        // A map onto a name that isn't a tag is refused, and writes nothing.
        assertEquals(MoodTagEdit.REFUSED, repository.mapOldName("Bakery", "Seaside"))
        coVerify(exactly = 3) { fileRepository.saveFileLocally(any(), any()) }
    }

    @Test
    fun `a read-only device renames, merges and maps nothing`() = runTest {
        stored = """{ "tags": [ "Bakery", "Choir", "Seaside" ] }"""
        repository.ensureLoaded()
        VaultWriteGate.readOnly = true

        assertEquals(MoodTagEdit.REFUSED, repository.rename("Bakery", "Baking", null))
        assertEquals(MoodTagEdit.REFUSED, repository.merge("Choir", "Seaside"))
        assertEquals(MoodTagEdit.REFUSED, repository.mapOldName("Old library", "Seaside"))
        assertEquals(MoodTagEdit.REFUSED, repository.bringBack("Old library", "places"))

        assertEquals(listOf("Bakery", "Choir", "Seaside"), repository.tags.value.map { it.name })
        assertEquals(emptyMap<String, String>(), repository.aliases.value)
        coVerify(exactly = 0) { fileRepository.saveFileLocally(any(), any()) }
        verify(exactly = 0) { pushScheduler.requestPush() }
    }

    @Test
    fun `the Mood Meter words load with the tags, and a replace is written beside them and pushed (15_0's MW)`() = runTest {
        storedWords = """{ "slots": [ { "slot": "excited", "key": "excited", "label": "Pumped" } ] }"""
        repository.ensureLoaded()
        assertEquals("Pumped", repository.meterWords.value.byKey("excited")?.label)

        assertEquals(MeterWordSave.SAVED, repository.replaceMeterWord("excited", "Thrilled"))

        val file = json.decodeFromString(MeterWordsFile.serializer(), storedWords!!)
        assertEquals(listOf(MeterSlotEntry("excited", "thrilled", "Thrilled")), file.slots)
        assertEquals(listOf(MeterWordEntry("excited", "Pumped", "charged")), file.retired)
        assertEquals("Pumped", repository.meterWords.value.byKey("excited")?.label)
        assertEquals("Thrilled", repository.meterWords.value.slots[0].label)
        verify { pushScheduler.requestPush() }
        assertNull(stored)
    }

    @Test
    fun `the words are read from disk before a change, an unreadable file is moved aside, a read-only device changes none (15_0's MW)`() = runTest {
        repository.ensureLoaded()
        assertEquals(MeterWords.BUILT_IN, repository.meterWords.value)
        // A sync brought words changed since.
        storedWords = """{ "slots": [ { "slot": "down", "key": "sunk", "label": "Sunk" } ] }"""
        assertEquals(MeterWordSave.SAVED, repository.renameMeterWord("excited", "Pumped"))
        assertEquals(setOf("excited", "down"), json.decodeFromString(MeterWordsFile.serializer(), storedWords!!).slots.map { it.slot }.toSet())

        storedWords = "{ not json"
        every { fileRepository.moveAsideCorrupt(MoodTagRepository.WORDS_PATH) } returns File("mood_meter_words.json.corrupt-1")
        assertEquals(MeterWordSave.SAVED, repository.restoreMeterWord("excited"))
        verify { fileRepository.moveAsideCorrupt(MoodTagRepository.WORDS_PATH) }
        assertEquals(listOf(MeterSlotEntry("down", "sunk", "Sunk")), json.decodeFromString(MeterWordsFile.serializer(), storedWords!!).slots)

        VaultWriteGate.readOnly = true
        val before = storedWords
        assertEquals(MeterWordSave.REFUSED, repository.renameMeterWord("down", "Low"))
        assertEquals(before, storedWords)
    }

    @Test
    fun `a sync's reload reads the words pulled, and a file gone means the built-in words (15_0's MW)`() = runTest {
        repository.ensureLoaded()
        storedWords = """{ "slots": [ { "slot": "down", "key": "sunk", "label": "Sunk" } ] }"""

        repository.reload()
        assertEquals("Sunk", repository.meterWords.value.slots[19].label)

        storedWords = null
        repository.reload()
        assertEquals(MeterWords.BUILT_IN, repository.meterWords.value)
    }
}

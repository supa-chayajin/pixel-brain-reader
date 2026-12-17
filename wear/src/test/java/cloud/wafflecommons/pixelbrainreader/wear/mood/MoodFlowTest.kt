package cloud.wafflecommons.pixelbrainreader.wear.mood

import cloud.wafflecommons.pixelbrainreader.bridge.WatchMood
import cloud.wafflecommons.pixelbrainreader.bridge.WatchQuadrant
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTagGroup
import cloud.wafflecommons.pixelbrainreader.bridge.WatchWord
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodStep.CLOSER
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodStep.ENERGY
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodStep.FACE
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodStep.TAGS
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodStep.WORDS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class MoodFlowTest {

    private fun words(vararg keys: String) = keys.map { WatchWord(it, it) }

    private val meter = listOf(
        WatchQuadrant("charged", "Charged", words("excited", "proud")),
        WatchQuadrant("calm", "Calm", words("content", "relaxed")),
        WatchQuadrant("tense", "Tense", words("stressed")),
        WatchQuadrant("drained", "Drained", words("tired"))
    )
    private val vocabulary = MoodVocabulary(tags = listOf("walk", "coffee"), meter = meter)

    private val zone: ZoneId = ZoneId.of("Europe/Paris")

    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()

    private val tap = at("2026-12-12T09:00")

    private fun logged(score: Int) = MoodFlow.logged(MoodDraft(), "c1", score, tap.toEpochMilli())

    private fun MoodDraft.energy(key: String) = MoodFlow.pickEnergy(this, key, vocabulary)

    private fun MoodDraft.closer(key: String) = MoodFlow.pickCloser(this, key, vocabulary)

    @Test
    fun `before a check-in, only the face`() {
        assertEquals(listOf(FACE), MoodFlow.steps(MoodDraft(), vocabulary))
        assertEquals(FACE, MoodFlow.shown(MoodDraft(step = TAGS), vocabulary))
    }

    @Test
    fun `a logged face opens on the energy`() {
        val draft = logged(4)

        assertEquals(ENERGY, MoodFlow.shown(draft, vocabulary))
        assertNull(MoodFlow.previous(draft, vocabulary))
        assertEquals(tap.toEpochMilli(), draft.loggedAt)
    }

    @Test
    fun `a face logged after one the watch couldn't keep drops the line saying so`() {
        val draft = MoodFlow.logged(MoodDraft(notKept = true), "c2", 3, tap.toEpochMilli())

        assertFalse(draft.notKept)
        assertEquals("c2", draft.checkIn)
    }

    @Test
    fun `a check-in held 10 minutes or since another day is finished when the screen comes back`() {
        val draft = logged(4).energy("low")

        assertFalse(MoodFlow.expired(draft, at("2026-12-12T09:09:59"), zone))
        assertTrue(MoodFlow.expired(draft, at("2026-12-12T09:10"), zone))
        assertTrue(MoodFlow.expired(draft, at("2026-12-12T15:00"), zone))
        // Logged at 23:58, back at 00:01: another day, though only 3 minutes later.
        val late = MoodFlow.logged(MoodDraft(), "c3", 4, at("2026-12-12T23:58").toEpochMilli())
        assertFalse(MoodFlow.expired(late, at("2026-12-12T23:59"), zone))
        assertTrue(MoodFlow.expired(late, at("2026-12-13T00:01"), zone))
    }

    @Test
    fun `a check-in logged after now, or at a moment the draft doesn't know, is finished too, and no check-in never is`() {
        assertTrue(MoodFlow.expired(logged(4), at("2026-12-12T08:59"), zone))
        assertTrue(MoodFlow.expired(logged(4).copy(loggedAt = null), at("2026-12-12T09:01"), zone))
        assertFalse(MoodFlow.expired(MoodDraft(), at("2026-12-14T09:00"), zone))
        assertFalse(MoodFlow.expired(MoodDraft(notKept = true), at("2026-12-14T09:00"), zone))
    }

    @Test
    fun `the closer page only in between, the words once a quadrant is known, the tags when the phone sent some`() {
        assertEquals(listOf(ENERGY, CLOSER, TAGS), MoodFlow.steps(logged(4), vocabulary))
        assertEquals(listOf(ENERGY, WORDS, TAGS), MoodFlow.steps(logged(4).energy("low"), vocabulary))
        assertEquals(listOf(ENERGY, CLOSER, TAGS), MoodFlow.steps(logged(4).energy("medium"), vocabulary))
        assertEquals(listOf(ENERGY, CLOSER, WORDS, TAGS), MoodFlow.steps(logged(4).energy("medium").closer("calm"), vocabulary))
        assertEquals(listOf(ENERGY, CLOSER, WORDS), MoodFlow.steps(logged(3).closer("drained"), vocabulary.copy(tags = emptyList())))
    }

    @Test
    fun `without the phone's Mood Meter words the closer and the words pages are skipped`() {
        val bare = MoodVocabulary()

        assertEquals(listOf(ENERGY), MoodFlow.steps(logged(3), bare))
        assertEquals(listOf(ENERGY), MoodFlow.steps(MoodFlow.pickEnergy(logged(5), "high", bare), bare))
    }

    @Test
    fun `Next and Back follow the pages shown`() {
        val draft = logged(4).energy("medium")

        assertEquals(CLOSER, MoodFlow.next(draft, vocabulary))
        val closer = draft.copy(step = CLOSER).closer("calm")
        assertEquals(WORDS, MoodFlow.next(closer, vocabulary))
        assertEquals(ENERGY, MoodFlow.previous(closer, vocabulary))
        assertNull(MoodFlow.next(closer.copy(step = TAGS), vocabulary))
    }

    @Test
    fun `a page no longer shown gives way to the one before its place`() {
        // On the words page, back on the energy, a high energy: the words page stays (Charged), the closer goes.
        val draft = logged(4).energy("medium").closer("calm").copy(step = CLOSER).energy("high")

        assertEquals(listOf(ENERGY, WORDS, TAGS), MoodFlow.steps(draft, vocabulary))
        assertEquals(ENERGY, MoodFlow.shown(draft, vocabulary))
    }

    @Test
    fun `the edge button reads Skip, Next once a pick is made, and Save on the last page`() {
        val draft = logged(4)

        assertEquals(MoodEdge.SKIP, MoodFlow.edge(draft, vocabulary))
        assertEquals(MoodEdge.NEXT, MoodFlow.edge(draft.energy("low"), vocabulary))
        assertEquals(MoodEdge.SKIP, MoodFlow.edge(draft.copy(step = TAGS).energy("low").copy(step = WORDS), vocabulary))
        assertEquals(MoodEdge.SAVE, MoodFlow.edge(draft.copy(step = TAGS), vocabulary))
        assertEquals(MoodEdge.SAVE, MoodFlow.edge(draft, MoodVocabulary()))
    }

    @Test
    fun `a second tap takes an energy back`() {
        val draft = logged(5).energy("high").energy("high")

        assertNull(draft.energy)
        assertEquals(true, draft.energyTouched)
    }

    @Test
    fun `the quadrant shown carries over as the pick while it is still one`() {
        // 5 + high shows Charged; medium puts it between Charged and Calm: Charged stays, picked.
        val carried = logged(5).energy("high").energy("medium")
        assertEquals("charged", carried.pick)
        assertEquals("charged", MoodFlow.quadrant(carried))

        // A pick the new energy derives isn't written: low derives Calm.
        val derived = logged(4).energy("medium").closer("charged").energy("low")
        assertNull(derived.pick)
        assertEquals("calm", MoodFlow.quadrant(derived))
    }

    @Test
    fun `a closer key that isn't a candidate changes nothing, a second tap takes the pick back`() {
        val draft = logged(4).energy("medium")

        assertEquals(draft, draft.closer("tense"))
        assertEquals(draft, draft.closer("serene"))
        assertNull(draft.closer("calm").closer("calm").pick)
    }

    @Test
    fun `the words the new quadrant doesn't offer go`() {
        val calm = MoodFlow.toggleWord(logged(4).energy("low"), "content")
        assertEquals(listOf("content"), calm.feelings)

        val charged = calm.energy("high")
        assertEquals(emptyList<String>(), charged.feelings)
        assertEquals(true, charged.feelingsTouched)
    }

    @Test
    fun `the details carry only what was touched, a pick taken back as empty`() {
        val draft = MoodFlow.toggleTag(logged(4).energy("medium").closer("calm").closer("calm"), "walk")

        val details = MoodFlow.details(draft, id = "d1", at = 7L)

        assertEquals("c1", details?.checkIn)
        assertEquals(4, details?.score)
        assertEquals("medium", details?.energy)
        assertEquals("", details?.quadrant)
        assertNull(details?.feelings)
        assertEquals(listOf("walk"), details?.tags)
    }

    @Test
    fun `an energy taken back is sent as empty, a derived quadrant never sent as a pick`() {
        // 4 + low showed Calm; without the energy it sits between Charged and Calm, and Calm carries over
        // as the pick, as the phone's sheet carries it (carriedPick).
        val back = MoodFlow.details(logged(4).energy("low").energy("low"), id = "d1", at = 7L)
        assertEquals("", back?.energy)
        assertEquals("calm", back?.quadrant)

        val untouched = MoodFlow.details(logged(4).energy("high"), id = "d0", at = 7L)
        assertNull(untouched?.quadrant)

        val derived = MoodFlow.details(logged(4).energy("medium").closer("calm").energy("low"), id = "d2", at = 7L)
        assertEquals("low", derived?.energy)
        assertEquals("", derived?.quadrant)

        val picked = MoodFlow.details(logged(3).closer("drained"), id = "d3", at = 7L)
        assertEquals("drained", picked?.quadrant)
        assertNull(picked?.energy)
    }

    @Test
    fun `no details before a check-in or while nothing was touched`() {
        assertNull(MoodFlow.details(MoodDraft(), id = "d1", at = 7L))
        assertNull(MoodFlow.details(logged(4), id = "d1", at = 7L))
    }

    @Test
    fun `the same details sign the same, whatever their id and moment`() {
        val draft = logged(4).energy("low")
        val first = MoodFlow.details(draft, id = "d1", at = 7L)!!
        val again = MoodFlow.details(draft, id = "d2", at = 9L)!!
        val other = MoodFlow.details(draft.energy("high"), id = "d3", at = 9L)!!

        assertEquals(MoodFlow.signature(first), MoodFlow.signature(again))
        assertNotEquals(MoodFlow.signature(first), MoodFlow.signature(other))
    }

    @Test
    fun `the classic faces until the phone sends five`() {
        assertEquals(MoodVocabulary.CLASSIC_FACES, MoodVocabulary.of(null).faces)
        assertEquals(MoodVocabulary.CLASSIC_FACES, MoodVocabulary.of(WatchState(mood = WatchMood(faces = listOf("a", "b")))).faces)
        val own = listOf("1", "2", "3", "4", "5")
        assertEquals(own, MoodVocabulary.of(WatchState(mood = WatchMood(faces = own))).faces)
    }

    @Test
    fun `a quadrant's label comes from the phone, else this version's`() {
        assertEquals("Calm", vocabulary.quadrantLabel("calm"))
        assertEquals("Drained", MoodVocabulary().quadrantLabel("drained"))
    }

    @Test
    fun `the tag book by category, in the phone's order, each tag once, an empty group left out`() {
        val state = WatchState(
            mood = WatchMood(
                tags = listOf("walk"),
                tagBook = listOf(
                    WatchTagGroup("activities", "Activities", listOf("walk", "coffee", " ")),
                    WatchTagGroup("people", "", listOf("walk", "family")),
                    WatchTagGroup("places", "Places", listOf(" ")),
                    WatchTagGroup("custom", "", listOf("garden"))
                )
            )
        )
        val vocabulary = MoodVocabulary.of(state)

        assertEquals(
            listOf(
                MoodVocabulary.TagGroup("activities", "Activities", listOf("walk", "coffee")),
                MoodVocabulary.TagGroup("people", "People", listOf("family")),
                MoodVocabulary.TagGroup("custom", "custom", listOf("garden"))
            ),
            vocabulary.tagGroups
        )
        assertEquals(listOf("walk", "coffee", "family", "garden"), vocabulary.offeredTags)
    }

    @Test
    fun `a 14_0 phone sends no tag book, so its six most used are offered`() {
        val vocabulary = MoodVocabulary.of(WatchState(mood = WatchMood(tags = listOf("walk", "coffee"))))

        assertEquals(emptyList<MoodVocabulary.TagGroup>(), vocabulary.tagGroups)
        assertEquals(listOf("walk", "coffee"), vocabulary.offeredTags)
    }

    @Test
    fun `the tags page comes when only the tag book has tags`() {
        val bookOnly = MoodVocabulary(meter = meter, tagGroups = listOf(MoodVocabulary.TagGroup("people", "People", listOf("family"))))

        assertEquals(TAGS, MoodFlow.steps(logged(4), bookOnly).last())
        assertEquals(listOf(FACE), MoodFlow.steps(MoodDraft(), bookOnly))
    }
}

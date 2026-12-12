package app.trosic.core.deezer

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TolerantJsonTest {

    private fun obj(json: String) = JsonParser.parseString(json.trimIndent()).asJsonObject

    // ------------------------------------------------------------------ texts

    @Test
    fun anArrayOfStringsIsReadFromTheArrayItself() {
        // texts() is the reader for callers holding the array rather than a path to it.
        assertEquals(listOf("a", "b"), JsonParser.parseString("""["a","b"]""").asJsonArray.texts())
    }

    @Test
    fun anArrayOfStringsSkipsWhatIsNotAName() {
        // A name is never a nested object, so one among the values is a malformed response.
        val array = JsonParser.parseString("""["a",{"b":1},null,"c"]""").asJsonArray
        assertEquals(listOf("a", "c"), array.texts())
    }

    @Test
    fun anArrayOfStringsUnwrapsOneLevelOfNesting() {
        // Deezer sends contributors both flat and nested one level.
        val array = JsonParser.parseString("""[["a","b"],["c"]]""").asJsonArray
        assertEquals(listOf("a", "b", "c"), array.texts())
    }

    @Test
    fun aMissingArrayReadsAsNoStrings() {
        assertEquals(emptyList<String>(), (null as com.google.gson.JsonArray?).texts())
    }

    // ------------------------------------------------------------------ firstText

    @Test
    fun theTwoApisSpellTheSameTitleTwoWays() {
        assertEquals("Get Lucky", obj("""{"SNG_TITLE":"Get Lucky"}""").firstText("SNG_TITLE", "title"))
        assertEquals("Get Lucky", obj("""{"title":"Get Lucky"}""").firstText("SNG_TITLE", "title"))
    }

    @Test
    fun anEmptyEarlierKeyFallsThroughToTheLaterOne() {
        // The gateway sends "" for a field it means to omit. Treating that as the answer would
        // blank a title the public spelling actually carries.
        assertEquals("Get Lucky", obj("""{"SNG_TITLE":"","title":"Get Lucky"}""").firstText("SNG_TITLE", "title"))
    }

    @Test
    fun textIsDecodedOfEntitiesAtTheRead() {
        assertEquals("J'ai", obj("""{"SNG_TITLE":"J&#039;ai"}""").firstText("SNG_TITLE"))
    }

    @Test
    fun aMissingFieldIsNullNotAnEmptyString() {
        assertNull(obj("""{}""").firstText("SNG_TITLE", "title"))
        assertNull(obj("""{"SNG_TITLE":null}""").firstText("SNG_TITLE"))
        assertNull(obj("""{"SNG_TITLE":"   "}""").firstTextOrNull("SNG_TITLE"))
    }

    // ------------------------------------------------------------------ firstLong

    @Test
    fun aNumberAndItsStringSpellingAreTheSameNumber() {
        // `"200000"` is what one endpoint sends and `200000` what the next does.
        assertEquals(200000L, obj("""{"NB_TRAK":200000}""").firstLong("NB_TRAK", "nb_tracks"))
        assertEquals(200000L, obj("""{"nb_tracks":"200000"}""").firstLong("NB_TRAK", "nb_tracks"))
        assertEquals(200000L, obj("""{"nb_tracks":" 200000 "}""").firstLong("NB_TRAK", "nb_tracks"))
    }

    @Test
    fun aFloatThatHappensToBeWholeStillReadsAsALong() {
        assertEquals(12L, obj("""{"n":12.0}""").firstLong("n"))
        assertEquals(12L, obj("""{"n":"12.0"}""").firstLong("n"))
    }

    @Test
    fun realFractionsAndJunkAreRejectedRatherThanRounded() {
        // A duration of 3.5 seconds is not 3 or 4 seconds; refusing is honest.
        assertNull(obj("""{"n":3.5}""").firstLong("n"))
        assertNull(obj("""{"n":"abc"}""").firstLong("n"))
        assertNull(obj("""{"n":true}""").firstLong("n"))
    }

    @Test
    fun firstIntNarrowsAndRefusesToOverflow() {
        assertEquals(5, obj("""{"n":"5"}""").firstInt("n"))
        assertNull(obj("""{"n":99999999999}""").firstInt("n"))
    }

    // ------------------------------------------------------------------ firstBoolean

    @Test
    fun flagsArriveAsBooleansNumbersAndStrings() {
        assertTrue(obj("""{"f":true}""").firstBoolean("f")!!)
        assertTrue(obj("""{"f":1}""").firstBoolean("f")!!)
        assertTrue(obj("""{"f":"1"}""").firstBoolean("f")!!)
        assertTrue(obj("""{"f":"true"}""").firstBoolean("f")!!)
        assertFalse(obj("""{"f":0}""").firstBoolean("f")!!)
        assertFalse(obj("""{"f":"false"}""").firstBoolean("f")!!)
    }

    @Test
    fun anAbsentFlagIsNullRatherThanFalse() {
        // "Deezer did not mention it" and "Deezer said no" are different answers, and a caller
        // that treats them alike will hide a feature that was never refused.
        assertNull(obj("""{}""").firstBoolean("explicit_lyrics"))
    }

    // ------------------------------------------------------------------ versionedTitle

    @Test
    fun theGatewayTitleGainsItsVersion() {
        assertEquals("Get Lucky (Radio Edit)", versionedTitle("Get Lucky", "(Radio Edit)"))
    }

    @Test
    fun aTitleThatAlreadyCarriesItsVersionIsLeftAlone() {
        // The public API's title ends with the version; appending it unconditionally produced
        // "Song (Remix) (Remix)".
        assertEquals("Get Lucky (Radio Edit)", versionedTitle("Get Lucky (Radio Edit)", "(Radio Edit)"))
        assertEquals("Get Lucky (Radio Edit)", versionedTitle("Get Lucky (Radio Edit)", "Radio Edit"))
    }

    @Test
    fun aBlankOrMissingVersionChangesNothing() {
        assertEquals("Get Lucky", versionedTitle("Get Lucky", null))
        assertEquals("Get Lucky", versionedTitle("Get Lucky", ""))
        assertEquals("Get Lucky", versionedTitle("Get Lucky", "   "))
        assertNull(versionedTitle(null, "(Remix)"))
    }

    @Test
    fun theVersionMatchIgnoresCase() {
        assertEquals("Song (LIVE)", versionedTitle("Song (LIVE)", "(live)"))
    }

    // ------------------------------------------------------------------ artistsOf

    @Test
    fun shapeOneIsAnArtistsList() {
        val artists = artistsOf(
            obj("""{"ARTISTS":[{"ART_ID":"27","ART_NAME":"Daft Punk"},{"ART_ID":"1","ART_NAME":"Pharrell"}]}"""),
        )
        assertEquals(listOf("Daft Punk", "Pharrell"), artists.map { it.name })
        assertEquals(listOf("27", "1"), artists.map { it.id })
    }

    @Test
    fun shapeTwoIsAContributorsList() {
        val artists = artistsOf(obj("""{"contributors":[{"id":27,"name":"Daft Punk"}]}"""))
        assertEquals(listOf("Daft Punk"), artists.map { it.name })
        assertEquals(listOf("27"), artists.map { it.id })
    }

    @Test
    fun shapeThreeIsTheContributorNamesOfASongGetDataAnswer() {
        // This shape has names only. A single name keeps the track's ART_ID; several cannot be
        // told apart, so they carry none rather than all claiming the same artist.
        val single = artistsOf(obj("""{"ART_ID":"27","SNG_CONTRIBUTORS":{"main_artist":["Daft Punk"]}}"""))
        assertEquals(listOf("Daft Punk"), single.map { it.name })
        assertEquals(listOf("27"), single.map { it.id })

        val many = artistsOf(
            obj("""{"ART_ID":"27","SNG_CONTRIBUTORS":{"main_artist":["Daft Punk","Pharrell"]}}"""),
        )
        assertEquals(listOf("Daft Punk", "Pharrell"), many.map { it.name })
        assertEquals(listOf(null, null), many.map { it.id })
    }

    @Test
    fun shapeThreeAcceptsTheOtherSpellingOfTheKey() {
        val artists = artistsOf(obj("""{"SNG_CONTRIBUTORS":{"mainartist":["Daft Punk"]}}"""))
        assertEquals(listOf("Daft Punk"), artists.map { it.name })
    }

    @Test
    fun shapeFourIsASingleArtistObject() {
        val artists = artistsOf(obj("""{"artist":{"id":27,"name":"Daft Punk"}}"""))
        assertEquals(listOf("Daft Punk"), artists.map { it.name })
        assertEquals(listOf("27"), artists.map { it.id })
    }

    @Test
    fun shapeFiveIsABareNameOnTheRecord() {
        val artists = artistsOf(obj("""{"ART_ID":"27","ART_NAME":"Daft Punk"}"""))
        assertEquals(listOf("Daft Punk"), artists.map { it.name })
        assertEquals(listOf("27"), artists.map { it.id })
    }

    @Test
    fun aRecordWithNoArtistAnywhereYieldsNone() {
        assertTrue(artistsOf(obj("""{"SNG_ID":"1"}""")).isEmpty())
    }

    @Test
    fun artistNamesAreDecodedOfEntities() {
        assertEquals(listOf("Simon & Garfunkel"), artistsOf(obj("""{"ART_NAME":"Simon &amp; Garfunkel"}""")).map { it.name })
    }

    // ------------------------------------------------------------------ end to end

    @Test
    fun aTrackFromEitherApiEndsUpWithTheSameTitleAndArtist() {
        val gateway = Track.fromPrivateJson(
            obj(
                """{"SNG_ID":"3135556","SNG_TITLE":"Get Lucky","VERSION":"(Radio Edit)",
                    "ARTISTS":[{"ART_ID":"27","ART_NAME":"Daft Punk"}],
                    "DURATION":369,"TRACK_NUMBER":"1"}""",
            ),
        )
        val public = trackFromPublicJson(
            obj(
                """{"id":3135556,"title":"Get Lucky (Radio Edit)","duration":369,
                    "artist":{"id":27,"name":"Daft Punk"}}""",
            ),
        )!!

        assertEquals("Get Lucky (Radio Edit)", gateway.title)
        assertEquals("Get Lucky (Radio Edit)", public.title)
        assertEquals(listOf("Daft Punk"), gateway.artists.map { it.name })
        assertEquals(listOf("Daft Punk"), public.artists.map { it.name })
        assertEquals(369, gateway.durationSeconds)
        assertEquals(369, public.durationSeconds)
    }

    @Test
    fun aTrackWhoseTitleIsEscapedRendersAsText() {
        val track = Track.fromPrivateJson(
            obj("""{"SNG_ID":"1","SNG_TITLE":"J&#039;ai","ART_NAME":"A&amp;B"}"""),
        )
        assertEquals("J'ai", track.title)
        assertEquals(listOf("A&B"), track.artists.map { it.name })
    }
}

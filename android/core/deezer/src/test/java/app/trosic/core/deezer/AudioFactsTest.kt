package app.trosic.core.deezer

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioFactsTest {
    @Test
    fun loudnessTargetsMinus14WithoutClipping() {
        assertEquals(1f, normalizationGain(null), .0001f)
        assertEquals(1f, normalizationGain(-14f), .0001f)
        assertEquals(3.1623f, normalizationGain(-24f), .001f)
        assertEquals(4f, normalizationGain(-40f), .0001f)
        assertEquals(1f, normalizationGain(-70.1f), .0001f)
        assertEquals(1f, normalizationGain(2f), .0001f)
    }

    @Test
    fun planCeilingTreatsAbsentFlagsAsCovered() {
        val options = { json: String -> JsonParser.parseString(json).asJsonObject }
        assertEquals(0, planIndexFromOptions(null))
        assertEquals(0, planIndexFromOptions(options("""{}""")))
        assertEquals(0, planIndexFromOptions(options("""{"web_lossless":1}""")))
        assertEquals(2, planIndexFromOptions(options("""{"web_lossless":0,"web_hq":true}""")))
        assertEquals(3, planIndexFromOptions(options("""{"web_lossless":0,"web_hq":0}""")))
        assertEquals(9, planQualityCap(0))
        assertEquals(3, planQualityCap(2))
        assertEquals(1, planQualityCap(3))
    }
}

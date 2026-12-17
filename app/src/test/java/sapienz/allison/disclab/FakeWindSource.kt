package sapienz.allison.disclab

import sapienz.allison.disclab.wind.Wind
import sapienz.allison.disclab.wind.WindResult
import sapienz.allison.disclab.wind.WindSource

/** Mock [WindSource] that counts its lookups in [lookups] and answers each with [result]. */
class FakeWindSource(var result: WindResult = WindResult.Found(Wind(4.2, 315.0))) : WindSource {
    /** Number of lookups. */
    var lookups = 0
        private set

    override suspend fun current(): WindResult {
        lookups++
        return result
    }
}

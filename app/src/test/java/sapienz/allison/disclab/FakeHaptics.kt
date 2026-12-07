package sapienz.allison.disclab

import sapienz.allison.disclab.haptics.Haptics

/** Mock [Haptics] that counts its vibrations. */
class FakeHaptics : Haptics {
    /** Number of release confirmations. */
    var releases = 0
        private set

    /** Number of result vibrations. */
    var results = 0
        private set

    override fun releaseRecorded() {
        releases++
    }

    override fun resultReady() {
        results++
    }
}

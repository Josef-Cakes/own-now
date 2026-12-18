package app.own.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class VoicePhaseTest {
    @Test fun tapsMatchTheCurrentRecognitionPhase() {
        assertEquals(VoiceTap.START, voiceTap(VoicePhase.IDLE))
        assertEquals(VoiceTap.CANCEL, voiceTap(VoicePhase.PREPARING))
        assertEquals(VoiceTap.FINISH, voiceTap(VoicePhase.LISTENING))
        assertEquals(VoiceTap.IGNORE, voiceTap(VoicePhase.PROCESSING))
    }
}

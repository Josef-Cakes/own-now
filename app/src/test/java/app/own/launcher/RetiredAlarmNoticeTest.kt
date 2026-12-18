package app.own.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RetiredAlarmNoticeTest {
    @Test fun enabledAlarmNeedsHandoff() {
        assertEquals(RetiredAlarmNotice(6, 35), retiredAlarmNotice(true, false, 6, 35))
    }

    @Test fun ringingAlarmNeedsHandoffEvenAfterThePendingFlagCleared() {
        assertEquals(RetiredAlarmNotice(21, 5), retiredAlarmNotice(false, true, 21, 5))
    }

    @Test fun offAlarmDoesNotTriggerAnUpgradeWarning() {
        assertNull(retiredAlarmNotice(false, false, 7, 0))
    }

    @Test fun invalidStoredTimeIsNotPresentedAsARealAlarm() {
        assertNull(retiredAlarmNotice(true, false, 24, 0))
        assertNull(retiredAlarmNotice(true, false, 8, 60))
    }
}

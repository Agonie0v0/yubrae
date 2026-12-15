package com.yubrae.app.ui.screens.settings

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RuleEditorValidationTest {
    @Test
    fun amountRequiresACaptureAndOptionalGroupsAllowZeroButNotOutOfRange() {
        val pattern = "(?:支付|消费)([0-9.]+)(元)"
        assertNull(validateCaptureGroups(pattern, "1", "2", "0", ""))
        assertNotNull(validateCaptureGroups("(", "1", "0", "0", "0"))
        assertNotNull(validateCaptureGroups("支付[0-9.]+", "1", "0", "0", "0"))
        assertNotNull(validateCaptureGroups(pattern, "0", "0", "0", "0"))
        assertNotNull(validateCaptureGroups(pattern, "3", "0", "0", "0"))
        assertNotNull(validateCaptureGroups(pattern, "1", "2", "-1", "0"))
        assertNotNull(validateCaptureGroups(pattern, "1", "2", "0", "3"))
    }
}

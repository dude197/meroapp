package app.mero.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistrationValidationTest {
    @Test
    fun acceptsRussianPhoneInCommonFormats() {
        assertTrue(isValidRegistrationPhone("+7 (999) 123-45-67"))
        assertTrue(isValidRegistrationPhone("89991234567"))
    }

    @Test
    fun rejectsIncompleteOrForeignPhone() {
        assertFalse(isValidRegistrationPhone("+7 999 123"))
        assertFalse(isValidRegistrationPhone("+1 999 123 4567"))
        assertFalse(isValidRegistrationPhone(""))
    }

    @Test
    fun acceptsOnlyAgeFromFourteenToOneHundredTwenty() {
        assertTrue(isValidRegistrationAge("14"))
        assertTrue(isValidRegistrationAge("25"))
        assertTrue(isValidRegistrationAge("120"))
        assertFalse(isValidRegistrationAge("13"))
        assertFalse(isValidRegistrationAge("121"))
        assertFalse(isValidRegistrationAge(""))
        assertFalse(isValidRegistrationAge("abc"))
    }
}

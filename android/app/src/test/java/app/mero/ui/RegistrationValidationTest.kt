package app.mero.ui

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistrationValidationTest {
    @Test
    fun acceptsRussianPhoneInCommonFormats() {
        assertTrue(isValidRegistrationPhone("+7 (999) 123-45-67"))
        assertTrue(isValidRegistrationPhone("89991234567"))
        assertTrue(isValidRegistrationPhone("9991234567"))
    }

    @Test
    fun rejectsIncompleteOrForeignPhone() {
        assertFalse(isValidRegistrationPhone("+7 999 123"))
        assertFalse(isValidRegistrationPhone("+1 999 123 4567"))
        assertFalse(isValidRegistrationPhone("999123456"))
        assertFalse(isValidRegistrationPhone(""))
    }

    @Test
    fun formatsNationalPhoneWithoutChangingDigits() {
        assertEquals("", formatRegistrationPhone(""))
        assertEquals("999", formatRegistrationPhone("999"))
        assertEquals("999 123-45-67", formatRegistrationPhone("9991234567"))
        assertEquals("999 123-45-67", formatRegistrationPhone("99912345670000"))
    }

    @Test
    fun phoneCursorMappingsStayValidForEveryPartialNumber() {
        for (length in 0..10) {
            val original = "9".repeat(length)
            val transformed = RegistrationPhoneVisualTransformation.filter(AnnotatedString(original))
            for (offset in 0..length) {
                assertTrue(transformed.offsetMapping.originalToTransformed(offset) in 0..transformed.text.length)
            }
            for (offset in 0..transformed.text.length) {
                assertTrue(transformed.offsetMapping.transformedToOriginal(offset) in 0..length)
            }
        }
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

    @Test
    fun fullPhoneKeepsLastDigitAndRejectsExtraDigits() {
        assertEquals("+79991234567", normalizePhone("89991234567"))
        assertEquals("+79991234567", normalizePhone("+7 (999) 123-45-67"))
        assertEquals("+79991234567", normalizePhone("9991234567"))
        assertFalse(isValidRegistrationPhone("899912345678"))
        assertFalse(isValidRegistrationPhone("+7999123456"))
    }
}

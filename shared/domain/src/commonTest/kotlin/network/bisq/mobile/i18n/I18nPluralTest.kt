package network.bisq.mobile.i18n

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A plural key that is only in English yet must still pick its singular form in other languages,
 * since they fall back to the English text until translated.
 */
class I18nPluralTest {
    private val englishOnlyPluralKey = "mobile.shutdown.confirm.body.node"

    @AfterTest
    fun tearDown() {
        I18nSupport.initialize("en")
    }

    @Test
    fun `in English one picks the singular form`() {
        I18nSupport.initialize("en")

        assertEquals("$englishOnlyPluralKey.1".i18n(1), englishOnlyPluralKey.i18nPlural(1))
    }

    @Test
    fun `in English many picks the plural form`() {
        I18nSupport.initialize("en")

        assertEquals("$englishOnlyPluralKey.*".i18n(3), englishOnlyPluralKey.i18nPlural(3))
    }

    @Test
    fun `in an untranslated language one still picks the singular form`() {
        I18nSupport.initialize("es")

        assertEquals("$englishOnlyPluralKey.1".i18n(1), englishOnlyPluralKey.i18nPlural(1))
    }

    @Test
    fun `in an untranslated language many picks the plural form`() {
        I18nSupport.initialize("es")

        assertEquals("$englishOnlyPluralKey.*".i18n(3), englishOnlyPluralKey.i18nPlural(3))
    }
}

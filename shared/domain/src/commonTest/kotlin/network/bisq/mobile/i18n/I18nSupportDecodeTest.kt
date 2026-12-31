package network.bisq.mobile.i18n

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class I18nSupportDecodeTest {
    private val proofLogKey = "bisqEasy.tradeState.info.seller.phase3a.tradeLogMessage"
    private val noProofLogKey = "bisqEasy.tradeState.info.seller.phase3a.tradeLogMessage.noProofProvided"
    private val txId = "aaaa1111"

    @BeforeTest
    fun setup() {
        I18nSupport.initialize("es")
    }

    @AfterTest
    fun tearDown() {
        I18nSupport.initialize("en")
    }

    @Test
    fun `an English transaction ID label is shown in the receiver's language`() {
        val decoded = I18nSupport.decode(proofLogKey.i18nEncode("Alice", "Transaction ID", txId))

        assertEquals("Alice inició la transferencia de Bitcoin. ID de transacción: '$txId'", decoded)
    }

    @Test
    fun `an English preimage label is shown in the receiver's language`() {
        val decoded = I18nSupport.decode(proofLogKey.i18nEncode("Alice", "Preimage", txId))

        assertEquals("Alice inició la transferencia de Bitcoin. Preimagen: '$txId'", decoded)
    }

    @Test
    fun `a label in another language is shown as sent`() {
        val decoded = I18nSupport.decode(proofLogKey.i18nEncode("Alice", "Transaktions-ID", txId))

        assertEquals("Alice inició la transferencia de Bitcoin. Transaktions-ID: '$txId'", decoded)
    }

    @Test
    fun `an English receiver keeps the English label`() {
        I18nSupport.setLanguage("en")

        val decoded = I18nSupport.decode(proofLogKey.i18nEncode("Alice", "Transaction ID", txId))

        assertEquals("Alice initiated the Bitcoin transfer. Transaction ID: '$txId'", decoded)
    }

    @Test
    fun `the label only matches exactly`() {
        val decoded = I18nSupport.decode(proofLogKey.i18nEncode("Alice", "transaction id", txId))

        assertTrue(decoded.contains("transaction id: "), decoded)
        assertFalse(decoded.contains("ID de transacción"), decoded)
    }

    @Test
    fun `only the label argument is replaced`() {
        val decoded = I18nSupport.decode(proofLogKey.i18nEncode("Transaction ID", "Transaction ID", "Transaction ID"))

        assertEquals("Transaction ID inició la transferencia de Bitcoin. ID de transacción: 'Transaction ID'", decoded)
    }

    @Test
    fun `the label is not replaced with an unexpected argument count`() {
        val decoded = I18nSupport.decode(proofLogKey.i18nEncode("Alice", "Transaction ID", txId, "extra"))

        assertFalse(decoded.contains("ID de transacción"), decoded)
    }

    @Test
    fun `the label is not replaced in another log message`() {
        val decoded = I18nSupport.decode(noProofLogKey.i18nEncode("Transaction ID"))

        assertEquals("Transaction ID inició la transferencia de Bitcoin.", decoded)
    }

    @Test
    fun `placeholders and quotes in a peer argument are shown literally`() {
        val decoded = I18nSupport.decode(proofLogKey.i18nEncode("{1}", "Transaction ID", "{0}x"))

        assertEquals("{1} inició la transferencia de Bitcoin. ID de transacción: '{0}x'", decoded)
    }

    @Test
    fun `a very long argument is kept whole`() {
        val longProof = "f".repeat(10_000)

        val decoded = I18nSupport.decode(proofLogKey.i18nEncode("Alice", "Transaction ID", longProof))

        assertTrue(decoded.endsWith("ID de transacción: '$longProof'"))
    }

    @Test
    fun `an unknown key from a peer is not used as a pattern`() {
        val decoded = I18nSupport.decode("peer.{0}.key".i18nEncode("injected"))

        assertFalse(decoded.contains("injected"), decoded)
    }

    @Test
    fun `a text of only separators does not throw`() {
        I18nSupport.decode("$PARAM_SEPARATOR$PARAM_SEPARATOR")
        I18nSupport.decode("$PARAM_SEPARATOR$ARGS_SEPARATOR")
    }

    @Test
    fun `a key with a trailing separator and no arguments is shown unformatted`() {
        assertEquals("{0} inició la transferencia de Bitcoin.", I18nSupport.decode("$noProofLogKey$PARAM_SEPARATOR"))
    }

    @Test
    fun `i18nEnglish returns the English text whatever the language`() {
        assertEquals("Transaction ID", "$proofLogKey.paymentProof.MAIN_CHAIN".i18nEnglish())
        assertEquals("Preimage", "$proofLogKey.paymentProof.LN".i18nEnglish())
    }
}

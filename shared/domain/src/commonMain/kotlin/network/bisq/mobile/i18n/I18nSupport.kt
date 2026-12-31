package network.bisq.mobile.i18n

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import network.bisq.mobile.client.shared.BuildConfig
import network.bisq.mobile.data.utils.setDefaultLocale

// We use non-printing characters as separator. See: https://en.wikipedia.org/wiki/Delimiter#ASCII_delimited_text
const val ARGS_SEPARATOR: Char = 0x1f.toChar()
const val PARAM_SEPARATOR: Char = 0x1e.toChar()
const val DEFAULT_LANGUAGE_CODE = "en"

var bundles: List<ResourceBundle> = GeneratedResourceBundles_en.bundles.values.map { ResourceBundle(it) }

class I18nSupport {
    companion object {
        // Each generated bundle object is a large map built in its static initializer. Lazy values keep
        // app start from building the bundles of every language when only one is shown.
        val LANGUAGE_CODE_TO_BUNDLE_MAP =
            mapOf(
                "en" to lazy { GeneratedResourceBundles_en.bundles },
                "af-ZA" to lazy { GeneratedResourceBundles_af_ZA.bundles },
                "cs" to lazy { GeneratedResourceBundles_cs.bundles },
                "de" to lazy { GeneratedResourceBundles_de.bundles },
                "es" to lazy { GeneratedResourceBundles_es.bundles },
                "fr" to lazy { GeneratedResourceBundles_fr.bundles },
                "hi" to lazy { GeneratedResourceBundles_hi.bundles },
                "id" to lazy { GeneratedResourceBundles_id.bundles },
                "it" to lazy { GeneratedResourceBundles_it.bundles },
                "pcm-NG" to lazy { GeneratedResourceBundles_pcm.bundles },
                "pt-BR" to lazy { GeneratedResourceBundles_pt_BR.bundles },
                "ru" to lazy { GeneratedResourceBundles_ru.bundles },
                "tr" to lazy { GeneratedResourceBundles_tr.bundles },
                "vi" to lazy { GeneratedResourceBundles_vi.bundles },
            )

        var isReady: Boolean = false
            private set

        private val _currentLanguage = MutableStateFlow(DEFAULT_LANGUAGE_CODE)

        /**
         * Resolved language code matching the currently loaded [bundles].
         * Updated only after bundles and platform default locale are applied in [setLanguage].
         */
        val currentLanguage: StateFlow<String> = _currentLanguage.asStateFlow()

        fun initialize(languageCode: String = DEFAULT_LANGUAGE_CODE) {
            setLanguage(languageCode)
            isReady = true
        }

        fun setLanguage(languageCode: String = DEFAULT_LANGUAGE_CODE) {
            val bundleMapsByName = LANGUAGE_CODE_TO_BUNDLE_MAP[languageCode]?.value
            val resolvedLanguageCode = if (bundleMapsByName == null) DEFAULT_LANGUAGE_CODE else languageCode
            val resolvedBundles = bundleMapsByName ?: GeneratedResourceBundles_en.bundles
            val stagedBundles = resolvedBundles.values.map { ResourceBundle(it) }
            // Apply locale before committing bundles/language. If setDefaultLocale fails
            // (non-preview SecurityException), leave the previously active state intact.
            setDefaultLocale(resolvedLanguageCode)
            bundles = stagedBundles
            _currentLanguage.value = resolvedLanguageCode
        }

        fun has(key: String): Boolean = bundles.any { it.containsKey(key) }

        fun decode(encoded: String): String {
            if (encoded.isEmpty()) {
                return ""
            }

            val separator = PARAM_SEPARATOR
            if (!encoded.contains(separator)) {
                return if (has(encoded)) {
                    encoded.i18n()
                } else {
                    // If we don't find a key for the value we treat it as display string
                    encoded
                }
            }

            // Trailing empty tokens dropped, as in bisq2's Res.decode, so a text of only separators has no tokens
            val tokens = encoded.split(separator).dropLastWhile { it.isEmpty() }
            val key = tokens.firstOrNull() ?: ""
            // The text shown for an unknown key contains the key, which may come from a peer, so it is not formatted
            if (tokens.size <= 1 || !hasInLanguageOrEnglish(key)) {
                return key.i18n()
            }

            val argumentList = tokens[1]
            val arguments = argumentList.split(ARGS_SEPARATOR.toString()).toTypedArray()
            return key.i18n(*localizePaymentProofLabel(key, arguments))
        }

        /**
         * The payment proof trade log carries its proof label ("Transaction ID", "Preimage") as an argument.
         * Senders send it in English, older ones in their own language, so an argument equal to the English
         * label is replaced by the label in the receiver's language. Any other value is shown as sent.
         */
        private fun localizePaymentProofLabel(
            key: String,
            arguments: Array<String>,
        ): Array<String> {
            if (key != PAYMENT_PROOF_LOG_KEY || arguments.size != 3) return arguments
            val labelKey =
                PAYMENT_PROOF_RAILS
                    .map { PAYMENT_PROOF_LABEL_KEY_PREFIX + it }
                    .firstOrNull { englishText(it) == arguments[1] }
                    ?: return arguments
            return arguments.copyOf().also { it[1] = labelKey.i18n() }
        }

        private const val PAYMENT_PROOF_LOG_KEY = "bisqEasy.tradeState.info.seller.phase3a.tradeLogMessage"
        private const val PAYMENT_PROOF_LABEL_KEY_PREFIX = "$PAYMENT_PROOF_LOG_KEY.paymentProof."
        private val PAYMENT_PROOF_RAILS = listOf("MAIN_CHAIN", "LN")
    }
}

// access with key, e.g.:
// "chat.notifications.privateMessage.headline".i18n() when no no argument is passed
// and: "chat.notifications.offerTaken.message".i18n(1234) with one argument (or more if needed)
fun String.i18n(vararg arguments: Any): String {
    val pattern = i18n()
    val result = MessageFormat.format(pattern, arguments).replace("''", "'")
    return result
}

fun String.i18nPlural(number: Int): String {
    val pluralKey =
        when {
            number == 1 && hasInLanguageOrEnglish("$this.1") -> "$this.1"
            number == 0 && hasInLanguageOrEnglish("$this.0") -> "$this.0"
            else -> "$this.*"
        }
    return pluralKey.i18n(number)
}

// A key not translated yet falls back to English, so its plural forms have to be looked up there too.
private fun hasInLanguageOrEnglish(key: String): Boolean = has(key) || GeneratedResourceBundles_en.bundles.values.any { it.containsKey(key) }

fun has(key: String): Boolean = bundles.firstOrNull { it.containsKey(key) } != null

fun String.i18n(): String {
    val result =
        bundles
            .firstOrNull { it.containsKey(this) }
            ?.getString(this) ?: missingI18NPlaceholder(this)
    return result
}

private fun englishText(key: String): String? = GeneratedResourceBundles_en.bundles.values.firstNotNullOfOrNull { it[key] }

/**
 * The English text of the key, for an argument of a text sent to a peer, which the peer cannot translate.
 * The receiver replaces it with its own translation where it knows the argument, e.g. a proof label.
 */
fun String.i18nEnglish(): String = englishText(this) ?: missingI18NPlaceholder(this)

private fun missingI18NPlaceholder(key: String): String {
    val missingPlaceholderForKey = "MISSING: [${key.split(PARAM_SEPARATOR).first()}]"
    val defaultBundles = GeneratedResourceBundles_en.bundles.values
    return when {
        // is safe to relay only on this one because all BuildConfig debug are generated equal
        BuildConfig.IS_DEBUG -> missingPlaceholderForKey
        else -> defaultBundles.firstOrNull { it.containsKey(key) }?.get(key) ?: missingPlaceholderForKey
    }
}

fun String.i18nEncode(vararg arguments: Any): String =
    if (arguments.isEmpty()) {
        this
    } else {
        val args = arguments.joinToString(ARGS_SEPARATOR.toString())
        this + PARAM_SEPARATOR + args
    }

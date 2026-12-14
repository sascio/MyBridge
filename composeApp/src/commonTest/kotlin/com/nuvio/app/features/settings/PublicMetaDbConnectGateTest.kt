package com.nuvio.app.features.settings

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The "unavailable in this build" message is produced by exactly one branch in
 * [TrackingProviderCard]:
 *
 *     if (!credentialsConfigured) { TrackingBrandMessage(text = missingCredentialsMessage, ...) }
 *
 * and that branch also disables the Connect button above it
 * (`enabled = credentialsConfigured && !isLoading`). So for PublicMetaDB the flag
 * cannot depend on anything: a profile with no key must be able to open the API-key
 * dialog, and `credentialsConfigured` is the only thing standing in the way.
 *
 * Why this test reads source text
 * ------------------------------
 * The flag is a composable argument with no other seam: it is evaluated inside a
 * @Composable and cannot be observed from a unit test any other way. An earlier
 * version of this coverage asserted only the *value* of
 * `publicMetaDbCredentialsConfigured()` — which would have stayed green even if the
 * card stopped calling it, or if a second `credentialsConfigured =` argument
 * appeared. Reading the call site is what actually pins the wiring, so that is what
 * this does.
 *
 * This is a guard against regression in the wiring, not a substitute for device
 * testing: it cannot prove which APK is installed.
 */
class PublicMetaDbConnectGateTest {

    private val card: String = publicMetaDbProviderCardSource()

    @Test
    fun theConnectGateIsNotConditionalOnHavingAKeyAlready() {
        class Source(private val text: String) {
            fun argumentsNamed(name: String): List<String> =
                Regex("""\b${Regex.escape(name)}\s*=\s*([^,\n]+)""")
                    .findAll(text)
                    .map { it.groupValues[1].trim() }
                    .toList()
        }

        val arguments = Source(card).argumentsNamed("credentialsConfigured")

        assertTrue(
            arguments.isNotEmpty(),
            "the card must pass credentialsConfigured; found none in the call to TrackingProviderCard",
        )

        // `auth.isAuthenticated` was the bug: true only *after* a key is stored, so
        // the missing-key state disabled Connect and showed the error instead of
        // opening the dialog.
        arguments.forEach { value ->
            assertFalse(
                value.contains("isAuthenticated"),
                "credentialsConfigured must not be derived from an existing session; got `$value`",
            )
        }
    }

    @Test
    fun theConnectGateEvaluatesToTrueWithNoKey() {
        assertTrue(
            publicMetaDbCredentialsConfigured(),
            "a fresh profile has no key, so this is exactly the state the Connect button must work in",
        )
    }

    @Test
    fun theMessageTextIsTheOneUsersSee() {
        // Names the exact branch that renders it, so a future reader can find it
        // from the test and so a silent rename of the string is caught here.
        assertTrue(
            card.contains("settings_publicmetadb_missing_credentials"),
            "the card supplies settings_publicmetadb_missing_credentials as missingCredentialsMessage",
        )
    }

    private fun publicMetaDbProviderCardSource(): String {
        val relative = "src/commonMain/kotlin/com/nuvio/app/features/settings/PublicMetaDbProviderCard.kt"
        val candidates = listOf(
            java.io.File(relative),
            java.io.File("composeApp/$relative"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("PublicMetaDbProviderCard.kt not found from ${java.io.File(".").absolutePath}")
        return file.readText()
    }
}

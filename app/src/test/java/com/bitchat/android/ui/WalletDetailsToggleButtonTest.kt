package com.bitchat.android.ui

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.bitchat.android.ui.theme.BitchatTheme
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertTrue
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WalletDetailsToggleButtonTest {

    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain
        .outerRule(object : ExternalResource() {
            override fun before() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager)
                    .addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
            }
        })
        .around(compose)

    @Test
    fun rightmost_toggle_button_expands_and_collapses_wallet_details() {
        compose.setContent {
            BitchatTheme {
                var isExpanded by remember { mutableStateOf(false) }
                Column {
                    WalletDetailsToggleButton(
                        isExpanded = isExpanded,
                        onToggle = { isExpanded = !isExpanded }
                    )
                    if (isExpanded) {
                        Text("Wallet details content")
                    }
                }
            }
        }

        compose.onNodeWithContentDescription("Expand wallet details")
            .assertIsDisplayed()
            .performClick()
        compose.onNodeWithText("Wallet details content").assertIsDisplayed()

        compose.onNodeWithContentDescription("Collapse wallet details")
            .assertIsDisplayed()
            .performClick()
        assertTrue(
            compose.onAllNodesWithText("Wallet details content")
                .fetchSemanticsNodes()
                .isEmpty()
        )
    }
}

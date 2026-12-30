package com.nuvio.app.features.details.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Rule
import kotlin.test.Test

class DesktopCommunityCommentsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun commentsOpenInAWindowOfTheirOwn() {
        compose.setContent {
            MaterialTheme {
                Column(Modifier.size(640.dp, 360.dp).verticalScroll(rememberScrollState())) {
                    DesktopCommunityComments("anilist:1")
                    Text("More like this")
                }
            }
        }

        compose.onNodeWithText("More like this").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close comments").assertDoesNotExist()

        compose.onNodeWithText("Open comments").performClick()
        compose.onNodeWithContentDescription("Close comments").assertIsDisplayed().performClick()

        compose.onNodeWithContentDescription("Close comments").assertDoesNotExist()
        compose.onNodeWithText("More like this").assertIsDisplayed()
    }
}

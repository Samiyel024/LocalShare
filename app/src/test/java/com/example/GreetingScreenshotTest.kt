package com.example

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.example.ui.components.DeviceAvatar
import com.example.ui.theme.LocalShareTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GreetingScreenshotTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun avatar_component_renders() {
    composeTestRule.setContent {
      LocalShareTheme {
        DeviceAvatar(
          name = "Pixel 8 Pro",
          avatarIndex = 1,
          size = 64,
          isTrusted = true,
          modifier = Modifier.padding(16.dp)
        )
      }
    }

    // Assert initial letter "P" is rendered for "Pixel 8 Pro"
    composeTestRule.onNodeWithText("P").assertIsDisplayed()
  }
}

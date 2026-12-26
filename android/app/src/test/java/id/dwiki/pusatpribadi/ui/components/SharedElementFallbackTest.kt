package id.dwiki.pusatpribadi.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalSharedTransitionApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SharedElementFallbackTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun localsDefaultToNullAndSharedCardBoundsIsNoOpWhenIsolated() {
        var capturedShared: Any? = "unset"
        var capturedVisibility: Any? = "unset"

        compose.setContent {
            PusatTheme {
                capturedShared = LocalSharedTransitionScope.current
                capturedVisibility = LocalAnimatedVisibilityScope.current
                Box(Modifier.sharedCardBounds("tx-card-1")) {
                    Text("Isolated Card")
                }
            }
        }

        assertNull(capturedShared)
        assertNull(capturedVisibility)
        compose.onNodeWithText("Isolated Card").assertIsDisplayed()
    }

    @Test
    fun sharedCardBoundsRendersAndTransitionsInsideSharedTransitionLayout() {
        var showDetail by mutableStateOf(false)

        compose.setContent {
            PusatTheme {
                SharedTransitionLayout {
                    CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                        AnimatedContent(targetState = showDetail, label = "shared-test") { detail ->
                            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                if (!detail) {
                                    Box(Modifier.sharedCardBounds("tx-card-1")) {
                                        Text("Row Card")
                                    }
                                } else {
                                    Box(Modifier.sharedCardBounds("tx-card-1")) {
                                        Text("Detail Card")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        compose.onNodeWithText("Row Card").assertIsDisplayed()

        compose.runOnUiThread { showDetail = true }
        compose.waitForIdle()
        compose.onNodeWithText("Detail Card").assertIsDisplayed()
    }

    @Test
    fun sharedCardBoundsFallsBackCleanlyUnderReducedMotion() {
        var showDetail by mutableStateOf(false)

        compose.setContent {
            PusatTheme {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    SharedTransitionLayout {
                        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                            AnimatedContent(targetState = showDetail, label = "reduced-shared-test") { detail ->
                                CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                    if (!detail) {
                                        Box(Modifier.sharedCardBounds("tx-card-1")) {
                                            Text("Row Reduced")
                                        }
                                    } else {
                                        Box(Modifier.sharedCardBounds("tx-card-1")) {
                                            Text("Detail Reduced")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        compose.onNodeWithText("Row Reduced").assertIsDisplayed()

        compose.runOnUiThread { showDetail = true }
        compose.waitForIdle()
        compose.onNodeWithText("Detail Reduced").assertIsDisplayed()
    }
}

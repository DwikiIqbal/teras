package id.dwiki.pusatpribadi.ui.hermes

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.remote.AttachmentBriefDto
import id.dwiki.pusatpribadi.data.remote.AttachmentDto
import id.dwiki.pusatpribadi.data.remote.ConfirmationDto
import id.dwiki.pusatpribadi.data.remote.HermesMessageDto
import id.dwiki.pusatpribadi.data.remote.HermesSessionDto
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class HermesScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun confirmationCardShowsBothButtons() {
        val ui = HermesUi(
            messages = listOf(
                HermesMessageDto(
                    id = 1,
                    role = "assistant",
                    kind = "confirmation",
                    content = "Hapus transaksi −Rp25.000 · WARUNG?",
                    status = "done",
                    createdAt = "2026-12-12T07:00:00Z",
                    confirmation = ConfirmationDto(
                        id = 9,
                        summary = "Hapus transaksi −Rp25.000 · WARUNG?",
                        status = "pending",
                    ),
                ),
            ),
        )
        compose.setContent {
            PusatTheme { HermesScreenContent(ui = ui, onSend = {}, onRetry = {}, onApprove = {}, onReject = {}) }
        }
        compose.onNodeWithText("Hapus transaksi −Rp25.000 · WARUNG?").assertIsDisplayed()
        compose.onNodeWithText("Setujui").assertIsDisplayed()
        compose.onNodeWithText("Tolak").assertIsDisplayed()
    }

    @Test
    fun decidedCardHasNoButtons() {
        val ui = HermesUi(
            messages = listOf(
                HermesMessageDto(
                    id = 1,
                    role = "assistant",
                    kind = "confirmation",
                    content = "Hapus transaksi −Rp25.000 · WARUNG?",
                    status = "done",
                    createdAt = "2026-12-12T07:00:00Z",
                    confirmation = ConfirmationDto(
                        id = 9,
                        summary = "Hapus transaksi −Rp25.000 · WARUNG?",
                        status = "approved",
                    ),
                ),
            ),
        )
        compose.setContent {
            PusatTheme { HermesScreenContent(ui = ui, onSend = {}, onRetry = {}, onApprove = {}, onReject = {}) }
        }
        compose.onNodeWithText("Disetujui").assertIsDisplayed()
        compose.onNodeWithText("Setujui").assertDoesNotExist()
        compose.onNodeWithText("Tolak").assertDoesNotExist()
    }

    @Test
    fun offlineBanner() {
        val ui = HermesUi(reachable = false)
        compose.setContent {
            PusatTheme { HermesScreenContent(ui = ui, onSend = {}, onRetry = {}, onApprove = {}, onReject = {}) }
        }
        compose.onNodeWithText("Hermes sedang offline").assertIsDisplayed()
    }

    @Test
    fun pendingAndSentAttachmentChipsVisible() {
        val ui = HermesUi(
            pendingAttachment = AttachmentDto(
                id = 3,
                filename = "catatan.pdf",
                contentType = "application/pdf",
                sizeBytes = 1024,
            ),
            messages = listOf(
                HermesMessageDto(
                    id = 1,
                    role = "user",
                    kind = "text",
                    content = "Tolong ringkas",
                    status = "done",
                    createdAt = "2026-12-12T08:00:00Z",
                    attachment = AttachmentBriefDto(
                        id = 2,
                        filename = "slide_ai.pptx",
                        contentType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                        sizeBytes = 4096,
                    ),
                ),
            ),
        )
        compose.setContent {
            PusatTheme { HermesScreenContent(ui = ui, onSend = {}, onRetry = {}, onApprove = {}, onReject = {}) }
        }
        compose.onNodeWithText("catatan.pdf").assertIsDisplayed()
        compose.onNodeWithText("slide_ai.pptx").assertIsDisplayed()
    }

    @Test
    fun sidebarDrawerOpensViaMenuAndHandlesSessionActions() {
        var created = false
        var selectedId: Long? = null
        var renamed: Pair<Long, String>? = null
        var deletedId: Long? = null

        val ui = HermesUi(
            sessions = listOf(
                HermesSessionDto(
                    id = 2L,
                    title = "Analisis Duit",
                    updatedAt = "2026-12-14T09:00:00Z",
                    lastMessagePreview = "Pengeluaran bulan ini",
                ),
                HermesSessionDto(
                    id = 1L,
                    title = "Obrolan Utama",
                    updatedAt = "2026-12-12T07:00:00Z",
                ),
            ),
            activeSessionId = 2L,
        )

        compose.setContent {
            PusatTheme {
                HermesScreenContent(
                    ui = ui,
                    onSend = {},
                    onRetry = {},
                    onApprove = {},
                    onReject = {},
                    onSelectSession = { selectedId = it },
                    onCreateSession = { created = true },
                    onRenameSession = { id, title -> renamed = id to title },
                    onDeleteSession = { deletedId = it },
                )
            }
        }

        // Open drawer via top-left menu button
        compose.onNodeWithContentDescription("Daftar sesi").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("+ Sesi baru").assertIsDisplayed()
        compose.onNodeWithText("Obrolan Utama").assertIsDisplayed()

        // Rename dialog
        compose.onNodeWithContentDescription("Opsi sesi Obrolan Utama")
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Edit nama").performClick()
        compose.onNodeWithText("Edit nama sesi").assertIsDisplayed()
        compose.onNodeWithText("Nama sesi").performTextClearance()
        compose.onNodeWithText("Nama sesi").performTextInput("Skripsi")
        compose.onNodeWithText("Simpan").performClick()
        assertEquals(1L to "Skripsi", renamed)

        // Delete dialog
        compose.onNodeWithContentDescription("Opsi sesi Obrolan Utama")
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Hapus").performClick()
        compose.onNodeWithText("Hapus sesi?").assertIsDisplayed()
        compose.onNodeWithText("Hapus").performClick()
        assertEquals(1L, deletedId)

        // Select session
        compose.onNodeWithText("Obrolan Utama").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(1L, selectedId)

        // Re-open and create new session
        compose.onNodeWithContentDescription("Daftar sesi").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("+ Sesi baru").performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(created)
    }
}

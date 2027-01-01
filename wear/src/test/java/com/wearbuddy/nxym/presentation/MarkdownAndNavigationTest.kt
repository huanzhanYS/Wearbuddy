package com.wearbuddy.nxym.presentation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.wearbuddy.nxym.data.CloudSettings
import com.wearbuddy.nxym.presentation.theme.AllThemeIds
import com.wearbuddy.nxym.presentation.theme.colorSchemeOf
import com.wearbuddy.nxym.vm.Overlay
import com.wearbuddy.nxym.vm.UiState
import com.wearbuddy.nxym.vm.WorkspaceState
import com.wearbuddy.nxym.vm.parentOverlayOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownAndNavigationTest {

    @Test
    fun parsesHeadingsListsQuotesCodeBlocksTablesAndDividers() {
        val md = """
            # 一级标题
            普通段落第一行
            普通段落第二行

            > 引用第一行
            > 引用第二行

            - [x] 已完成事项
            - [ ] 待办事项
              - 子条目

            ```kotlin
            val x = 42
            ```

            | 名称 | 状态 |
            | --- | --- |
            | 会话 | 正常 |

            ---
        """.trimIndent()

        val blocks = parseMarkdownBlocks(md)
        assertEquals(7, blocks.size)
        assertEquals(MarkdownBlock.Heading(1, "一级标题"), blocks[0])
        assertEquals(MarkdownBlock.Paragraph("普通段落第一行\n普通段落第二行"), blocks[1])
        assertEquals(MarkdownBlock.Quote("引用第一行\n引用第二行"), blocks[2])

        val list = blocks[3] as MarkdownBlock.ListItems
        assertEquals(3, list.items.size)
        assertEquals(true, list.items[0].checked)
        assertEquals("☑", list.items[0].bullet)
        assertEquals(false, list.items[1].checked)
        assertEquals(1, list.items[2].indent)

        assertEquals(MarkdownBlock.CodeBlock("kotlin", "val x = 42"), blocks[4])
        val table = blocks[5] as MarkdownBlock.Table
        assertEquals(listOf("名称", "状态"), table.headers)
        assertEquals(listOf(listOf("会话", "正常")), table.rows)
        assertEquals(MarkdownBlock.Divider, blocks[6])
    }

    @Test
    fun parsesUnclosedStreamingCodeFenceGracefully() {
        val blocks = parseMarkdownBlocks("回复中：\n```python\nprint('hi')")
        assertEquals(2, blocks.size)
        assertEquals(MarkdownBlock.Paragraph("回复中："), blocks[0])
        assertEquals(MarkdownBlock.CodeBlock("python", "print('hi')"), blocks[1])
    }

    @Test
    fun parsesInlineBoldItalicCodeStrikethroughAndLinks() {
        val annotated = parseInlineMarkdown(
            text = "包含 **粗体**、*斜体*、`code`、~~删除~~ 与 [官网](https://example.com)",
            primaryColor = Color.Cyan,
            codeBackground = Color.DarkGray,
            mutedColor = Color.Gray,
            boldColor = Color.White
        )
        assertEquals("包含 粗体、斜体、 code 、删除 与 官网", annotated.text)
        assertTrue(annotated.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertTrue(annotated.spanStyles.any { it.item.fontStyle == FontStyle.Italic })
        assertTrue(annotated.spanStyles.any { it.item.fontFamily == FontFamily.Monospace })
        assertTrue(annotated.spanStyles.any { it.item.textDecoration == TextDecoration.LineThrough })
        assertTrue(annotated.spanStyles.any { it.item.textDecoration == TextDecoration.Underline })
    }

    @Test
    fun parentOverlayChainKeepsChatScreenBeneathComposeModelPickerAndWorkspace() {
        val draftState = UiState(loggedIn = true, overlay = Overlay.Compose(null))
        assertEquals(Overlay.NewChat, parentOverlayOf(Overlay.Compose(null), draftState))
        assertNull(parentOverlayOf(Overlay.NewChat, draftState))

        val detailState = UiState(
            loggedIn = true,
            overlay = Overlay.Compose("task-9"),
            modelPickerReturnId = "task-9",
            workspace = WorkspaceState(taskId = "task-9")
        )
        assertEquals(Overlay.TaskDetail("task-9"), parentOverlayOf(Overlay.Compose("task-9"), detailState))
        assertEquals(Overlay.TaskDetail("task-9"), parentOverlayOf(Overlay.ModelPicker, detailState))
        assertEquals(Overlay.TaskDetail("task-9"), parentOverlayOf(Overlay.Workspace, detailState))
        assertEquals(Overlay.Accounts, parentOverlayOf(Overlay.Login, detailState))
        assertNull(parentOverlayOf(Overlay.Login, UiState(loggedIn = false)))
    }

    @Test
    fun expandedThemePalettesResolveDistinctColorsAndLabels() {
        assertTrue(AllThemeIds.size >= 10)
        val primaries = AllThemeIds.map { colorSchemeOf(it).primary }.toSet()
        assertEquals(AllThemeIds.size, primaries.size)
        val zh = stringsOf(CloudSettings.LANG_ZH)
        val en = stringsOf(CloudSettings.LANG_EN)
        AllThemeIds.forEach { id ->
            assertTrue(zh.themeLabel(id).isNotBlank())
            assertTrue(en.themeLabel(id).isNotBlank())
        }
    }
}

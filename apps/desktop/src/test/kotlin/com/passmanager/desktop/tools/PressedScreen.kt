package com.passmanager.desktop.tools

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import com.passmanager.desktop.ui.theme.PassManagerDesktopTheme
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Image
import org.jetbrains.skiko.MainUIDispatcher
import javax.swing.SwingUtilities

/** Drawn without a window; its controls are found by the names they have on screen. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class PressedScreen(width: Int, height: Int, content: @Composable () -> Unit) : AutoCloseable {

    private val scene = onUi {
        ImageComposeScene(width, height, coroutineContext = MainUIDispatcher) { PassManagerDesktopTheme(dark = true, content) }
    }
    private var now = 0L

    init {
        draw()
    }

    /** Several frames, because a sheet and its focus take three to settle. */
    fun draw(): Image = onUi {
        repeat(3) { scene.render(now).also { now += FrameNanos } }
        scene.render(now)
    }

    fun shows(name: String): Boolean = onUi { named(name) != null }

    fun count(name: String): Int = onUi { nodes().count { it.isCalled(name) } }

    fun boundsOf(name: String): Rect = onUi { checkNotNull(named(name)) { "nothing on screen is called “$name”" }.boundsInRoot }

    /** Of the only node that has [key]. */
    fun boundsOf(key: SemanticsPropertyKey<*>): Rect = onUi { nodes().single { key in it.config }.boundsInRoot }

    /** Whether the text [name] is on screen with nothing cut off. */
    fun showsWhole(name: String): Boolean = shows(name) && name !in cutOff()

    fun cutOff(): List<String> = onUi {
        val layouts = mutableListOf<TextLayoutResult>()
        nodes().forEach { it.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts) }
        // Not hasVisualOverflow, which is true of every text here.
        layouts
            .filter { it.multiParagraph.didExceedMaxLines || it.lineCount == 1 && it.multiParagraph.maxIntrinsicWidth > it.size.width }
            .map { it.layoutInput.text.text }
    }

    fun click(name: String) {
        press(boundsOf(name).center)
        release()
    }

    fun press(at: Offset, button: PointerButton = PointerButton.Primary) = send(PointerEventType.Press, at, button)

    fun move(at: Offset) = send(PointerEventType.Move, at, null)

    fun release() = send(PointerEventType.Release, last, held).also { held = null }

    fun key(key: Key, ctrl: Boolean = false): Unit = onUi {
        for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) scene.sendKeyEvent(KeyEvent(key, type, isCtrlPressed = ctrl))
        draw()
    }

    fun focus(name: String): Unit = onUi {
        generateSequence(nodes().firstOrNull { it.isField(name) } ?: named(name)) { it.parent }
            .firstNotNullOf { it.config.getOrNull(SemanticsActions.RequestFocus)?.action }.invoke()
        draw()
    }

    /** A character at a time. */
    fun type(text: String) = text.forEach { paste(it.toString()) }

    /** All of [text] at once. */
    fun paste(text: String): Unit = onUi {
        nodes().single { it.config.getOrNull(SemanticsProperties.Focused) == true }
            .config[SemanticsActions.InsertTextAtCursor].action?.invoke(AnnotatedString(text))
        draw()
    }

    /** What the field draws, which is not always what it holds. */
    fun textIn(name: String): String = onUi {
        val layout = mutableListOf<TextLayoutResult>()
        nodes().single { it.isField(name) }.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layout)
        layout.single().layoutInput.text.text
    }

    fun caretIn(name: String): Int = onUi { nodes().single { it.isField(name) }.config[SemanticsProperties.TextSelectionRange].end }

    fun wrongWith(name: String): String? =
        onUi { nodes().single { it.isField(name) }.config.getOrNull(SemanticsProperties.Error) }

    fun focused(): String? = onUi { nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }?.let(::nameOf) }

    fun scroll(at: Offset, by: Float): Unit = onUi {
        scene.sendPointerEvent(PointerEventType.Scroll, at, scrollDelta = Offset(0f, by))
        draw()
    }

    override fun close() = onUi { scene.close() }

    private var last = Offset.Zero
    private var held: PointerButton? = null

    private fun send(type: PointerEventType, at: Offset, button: PointerButton?): Unit = onUi {
        if (type == PointerEventType.Press) held = button
        last = at
        val down = held.takeIf { type != PointerEventType.Release }
        scene.sendPointerEvent(
            type, at, timeMillis = now / 1_000_000,
            buttons = PointerButtons(
                isPrimaryPressed = down == PointerButton.Primary,
                isSecondaryPressed = down == PointerButton.Secondary,
                isTertiaryPressed = down == PointerButton.Tertiary,
            ),
            button = button,
        )
        draw()
    }

    private fun nodes(): List<SemanticsNode> = scene.semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = false) }

    private fun SemanticsNode.isField(name: String) = SemanticsProperties.EditableText in config &&
        config.getOrNull(SemanticsProperties.ContentDescription) == listOf(name)

    /** Its own name, or that of the first thing in it. */
    private fun nameOf(node: SemanticsNode): String? =
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
            ?: node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
            ?: node.children.firstNotNullOfOrNull(::nameOf)

    private fun named(name: String): SemanticsNode? = nodes().firstOrNull { it.isCalled(name) }

    private companion object {
        const val FrameNanos = 100_000_000L
    }
}

/** On the app's drawing thread: Compose tidies up there after a frame, and another thread would change the scene meanwhile. */
internal fun <T> onUi(block: () -> T): T =
    if (SwingUtilities.isEventDispatchThread()) block() else runBlocking(MainUIDispatcher) { block() }

internal fun SemanticsNode.isCalled(name: String): Boolean =
    config.getOrNull(SemanticsProperties.ContentDescription)?.contains(name) == true ||
        config.getOrNull(SemanticsProperties.Text)?.any { it.text == name } == true

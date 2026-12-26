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

/** A screen a test can use: drawn without a window, its controls found by what they are called. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class PressedScreen(width: Int, height: Int, content: @Composable () -> Unit) : AutoCloseable {

    private val scene = onUi {
        ImageComposeScene(width, height, coroutineContext = MainUIDispatcher) { PassManagerDesktopTheme(dark = true, content) }
    }
    private var now = 0L

    init {
        draw()
    }

    /** Until what the last event started has settled: a sheet and its focus take three frames. */
    fun draw(): Image = onUi {
        repeat(3) { scene.render(now).also { now += FrameNanos } }
        scene.render(now)
    }

    fun shows(name: String): Boolean = onUi { named(name) != null }

    /** How many things on screen are called [name]. */
    fun count(name: String): Int = onUi { nodes().count { it.isCalled(name) } }

    fun boundsOf(name: String): Rect = onUi { checkNotNull(named(name)) { "nothing on screen is called “$name”" }.boundsInRoot }

    /** Where the one thing that has [key] is: a field takes text, a list has a scroll range. */
    fun boundsOf(key: SemanticsPropertyKey<*>): Rect = onUi { nodes().single { key in it.config }.boundsInRoot }

    /** Whether the text [name] is on screen with nothing cut off. */
    fun showsWhole(name: String): Boolean = shows(name) && name !in cutOff()

    /** The texts on screen with some of them cut off. */
    fun cutOff(): List<String> = onUi {
        val layouts = mutableListOf<TextLayoutResult>()
        nodes().forEach { it.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts) }
        // Its own word for it, hasVisualOverflow, is true of every text there is here.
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

    /** Gives the keyboard to the control [name] is written on. */
    fun focus(name: String): Unit = onUi {
        generateSequence(nodes().firstOrNull { it.isField(name) } ?: named(name)) { it.parent }
            .firstNotNullOf { it.config.getOrNull(SemanticsActions.RequestFocus)?.action }.invoke()
        draw()
    }

    /** Types [text] into whatever has the keyboard, a character at a time. */
    fun type(text: String) = text.forEach { paste(it.toString()) }

    /** Puts all of [text] at once into the field that has the keyboard. */
    fun paste(text: String): Unit = onUi {
        nodes().single { it.config.getOrNull(SemanticsProperties.Focused) == true }
            .config[SemanticsActions.InsertTextAtCursor].action?.invoke(AnnotatedString(text))
        draw()
    }

    /** What the field called [name] draws, which is not always what it holds. */
    fun textIn(name: String): String = onUi {
        val layout = mutableListOf<TextLayoutResult>()
        nodes().single { it.isField(name) }.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layout)
        layout.single().layoutInput.text.text
    }

    /** How far into its text the caret of the field called [name] is. */
    fun caretIn(name: String): Int = onUi { nodes().single { it.isField(name) }.config[SemanticsProperties.TextSelectionRange].end }

    /** What is said to be wrong with the field called [name]. */
    fun wrongWith(name: String): String? =
        onUi { nodes().single { it.isField(name) }.config.getOrNull(SemanticsProperties.Error) }

    /** What the thing that has the keyboard is called. */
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

    /** Its own name, or that of the first thing in it: a button is called what is written on it. */
    private fun nameOf(node: SemanticsNode): String? =
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
            ?: node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
            ?: node.children.firstNotNullOfOrNull(::nameOf)

    private fun named(name: String): SemanticsNode? = nodes().firstOrNull { it.isCalled(name) }

    private companion object {
        const val FrameNanos = 100_000_000L
    }
}

/**
 * Runs [block] on the thread the app draws on. Compose tidies up after a frame there, a moment
 * later, so a scene drawn on another thread is now and then changed by two at once.
 */
internal fun <T> onUi(block: () -> T): T =
    if (SwingUtilities.isEventDispatchThread()) block() else runBlocking(MainUIDispatcher) { block() }

/** Whether [name] is what the thing says it is, or what is written on it. */
internal fun SemanticsNode.isCalled(name: String): Boolean =
    config.getOrNull(SemanticsProperties.ContentDescription)?.contains(name) == true ||
        config.getOrNull(SemanticsProperties.Text)?.any { it.text == name } == true

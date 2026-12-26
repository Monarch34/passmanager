package com.passmanager.robots

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.text.AnnotatedString

internal fun hasRole(role: Role): SemanticsMatcher =
    SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

internal fun buttonNamed(label: String): SemanticsMatcher =
    hasRole(Role.Button) and (hasText(label) or hasContentDescription(label))

internal fun textFieldNamed(label: String): SemanticsMatcher =
    hasSetTextAction() and hasContentDescription(label)

/** What a field shows, with its dots or its slash, rather than the value it holds. */
internal fun draws(text: String): SemanticsMatcher =
    SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(text))

internal fun switchNamed(label: String): SemanticsMatcher =
    hasRole(Role.Switch) and hasText(label)

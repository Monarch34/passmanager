package com.passmanager.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.ui.theme.PillShape
import com.passmanager.ui.theme.atDrawingSize
import com.passmanager.vault.Attachment

private val TileShape = RoundedCornerShape(14.dp)
private const val TileDp = 72
private const val DiscDp = 24

/** Half the removal target, so that its centre is on the tile's corner. */
private const val Reach = Metrics.Size.TOUCH_TARGET / 2

@Composable
fun AttachmentTiles(
    attachments: List<Attachment>,
    onOpen: (Attachment) -> Unit,
    onRemove: (Attachment) -> Unit,
    modifier: Modifier = Modifier,
) {
    // No spacing: each tile's box already carries the reach of its corner button.
    Row(
        modifier
            .bleed(Metrics.Space.GUTTER.dp)
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = Metrics.Space.GUTTER.dp, bottom = Metrics.Space.XXS.dp),
    ) {
        attachments.forEach { attachment ->
            AttachmentTile(attachment, { onOpen(attachment) }, { onRemove(attachment) })
        }
    }
}

@Composable
private fun AttachmentTile(attachment: Attachment, onOpen: () -> Unit, onRemove: () -> Unit) {
    val name = attachment.filename.ifEmpty { "Attachment" }
    val picture = remember(attachment.id) {
        attachment.thumbnail?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }?.asImageBitmap()
    }

    // The box is larger than the tile, to hold the removal target: a touch outside its parent never reaches a child.
    Column(Modifier.width((TileDp + Reach).dp)) {
        Box(Modifier.size((TileDp + Reach).dp)) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .size(TileDp.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, TileShape)
                    .clickable(role = Role.Button, onClick = onOpen)
                    .semantics { contentDescription = "Open $name" },
                contentAlignment = Alignment.Center,
            ) {
                if (picture != null) {
                    Image(
                        bitmap = picture,
                        contentDescription = null,
                        modifier = Modifier.size(TileDp.dp).clip(TileShape),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Text(
                        attachment.filename.substringAfterLast('.', "").take(4).uppercase()
                            .ifEmpty { "FILE" },
                        style = MaterialTheme.typography.labelSmall.atDrawingSize(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            // Centred on the tile's corner: a tap on the tile must open the file, not ask to delete it (R-ATTACH-05).
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(Metrics.Size.TOUCH_TARGET.dp)
                    .clickable(role = Role.Button, onClick = onRemove)
                    .semantics { contentDescription = "Remove $name" },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(DiscDp.dp)
                        .background(MaterialTheme.colorScheme.surface, PillShape)
                        .border(Metrics.Stroke.HAIRLINE.dp, MaterialTheme.colorScheme.outlineVariant, PillShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(Glyphs.CLOSE, label = null, size = 14)
                }
            }
        }
        Text(
            name,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, end = Metrics.Space.XS.dp),
        )
    }
}

@Composable
fun AddAttachmentPill(label: String, glyph: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    SecondaryButton(label, onClick, modifier, glyph = glyph)
}

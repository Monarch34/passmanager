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

/** How far the removal target reaches past the tile's corner: half of it, so it is centred there. */
private const val Reach = Metrics.Size.TOUCH_TARGET / 2

/**
 * What is attached, as pictures rather than as a list of names.
 *
 * A row of file names says a photograph of a passport is attached. A row of photographs says
 * *which* photograph, which is the thing being looked for when four of them are attached to
 * one entry. The thumbnail was already made when the file was sealed, so drawing it costs
 * nothing extra — and it is the only part of an attachment that is kept outside the sealed
 * blob, so nothing has to be decrypted to draw this.
 */
@Composable
fun AttachmentTiles(
    attachments: List<Attachment>,
    onOpen: (Attachment) -> Unit,
    onRemove: (Attachment) -> Unit,
    modifier: Modifier = Modifier,
) {
    // No spacing of its own: each tile's box already carries the reach of its corner button,
    // and that is the gap between one tile and the next. Out to the screen's edges, with the
    // margin inside what scrolls: a tile cut by the edge says that there are more.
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

    // The tile sits in the lower left of a box half a touch target larger each way, so that the
    // removal target can be centred on the tile's corner and still be inside the box: a touch
    // outside its parent's bounds never reaches a child.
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
            // Removal is its own control, on the tile's corner and half outside it, so that a
            // tap on the tile opens the file (R-ATTACH-05). Laid inside the tile's top corner, its
            // touch target covered the tile's middle, and the tap meant to show a passport scan
            // asked to delete it.
            //
            // Drawn small and touched full size: the disc is 24dp, centred in a touch target
            // whose own centre is the tile's corner, so the target reaches a quarter of the way
            // into the tile and no further. The hairline keeps the disc apart from a photograph.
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

/** The dashed pill the design uses to add one: an outline that reads as a gap, not a button. */
@Composable
fun AddAttachmentPill(label: String, glyph: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    SecondaryButton(label, onClick, modifier, glyph = glyph)
}

package com.vkoukoutsas.taskmonium.core.designsystem.component

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * The one section-header style (UX-07): `labelLarge` in the primary color, marked as a heading so TalkBack users can
 * jump between sections. [inset] adds the list padding (16 dp sides, 16 dp above); turn it off inside a container
 * that already pads its content, such as the rule editor's column.
 */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, inset: Boolean = true) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .then(if (inset) Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp) else Modifier)
            .semantics { heading() },
    )
}

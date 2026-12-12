package dev.phillipslabs.comcord

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun Modifier.unreadSemantics(indicators: UnreadIndicators): Modifier {
    val status =
        buildList {
            if (indicators.dot) add("Unread messages")
            if (indicators.mentions == 1) add("1 mention")
            if (indicators.mentions > 1) add("${indicators.mentions} mentions")
        }.joinToString(", ")
    return if (status.isEmpty()) this else semantics { stateDescription = status }
}

@Composable
internal fun UnreadDot(modifier: Modifier = Modifier) {
    Box(modifier.size(8.dp).background(Color(0xFFF0F2F7), CircleShape))
}

@Composable
internal fun MentionBadge(
    mentions: Int,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
            .background(Color(0xFFA92743), CircleShape)
            .padding(horizontal = 4.dp, vertical = 1.dp)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Text(mentions.toString(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

package dev.phillipslabs.comcord

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import de.connect2x.trixnity.messenger.viewmodel.room.timeline.InputAreaViewModel

@Composable
internal fun ChannelComposer(
    input: InputAreaViewModel,
    placeholder: String,
    onSend: () -> Unit,
) {
    val inputText by input.textField.collectAsState()
    val canSend by input.isSendEnabled.collectAsState()
    val isAllowedToSendMessages by input.isAllowedToSendMessages.collectAsState()
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextField(
            value = inputText.text,
            onValueChange = { input.textField.update(it) },
            modifier = Modifier.weight(1f).testTag("composer"),
            placeholder = { Text(placeholder, color = TextMuted) },
            enabled = isAllowedToSendMessages,
        )
        Button(
            onClick = {
                onSend()
                input.sendMessage()
            },
            enabled = canSend && isAllowedToSendMessages,
        ) {
            Text("Send")
        }
    }
}

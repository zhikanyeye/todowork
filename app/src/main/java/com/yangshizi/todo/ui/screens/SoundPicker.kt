package com.yangshizi.todo.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yangshizi.todo.data.audio.AmbientAudioSynth
import com.yangshizi.todo.data.audio.RealAudioPlayer
import com.yangshizi.todo.ui.viewmodel.PomodoroViewModel

/** Direct background-audio selection without cycling through every option. */
@Composable
fun SoundPickerDialog(viewModel: PomodoroViewModel, onDismiss: () -> Unit) {
    val synthSound by viewModel.bgSoundType.collectAsStateWithLifecycle()
    val realSound by viewModel.realSoundType.collectAsStateWithLifecycle()
    val customMusic by viewModel.customMusicList.collectAsStateWithLifecycle()
    val selectedCustomIndex by viewModel.selectedCustomMusicIndex.collectAsStateWithLifecycle()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择背景音乐") },
        text = {
            LazyColumn(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                item {
                    SoundChoiceRow(
                        "无背景音",
                        synthSound == AmbientAudioSynth.SoundType.NONE && realSound == RealAudioPlayer.RealSound.NONE,
                        true
                    ) {
                        viewModel.setRealSound(RealAudioPlayer.RealSound.NONE)
                        onDismiss()
                    }
                }
                items(AmbientAudioSynth.SoundType.values().filter {
                    it != AmbientAudioSynth.SoundType.NONE &&
                        it != AmbientAudioSynth.SoundType.CUSTOM &&
                        it != AmbientAudioSynth.SoundType.FOCUS_PAD
                }) { sound ->
                    SoundChoiceRow(sound.displayName, synthSound == sound, false) {
                        viewModel.setSoundType(sound)
                        onDismiss()
                    }
                }
                items(RealAudioPlayer.RealSound.values().filter { it != RealAudioPlayer.RealSound.NONE }) { sound ->
                    SoundChoiceRow(sound.displayName, realSound == sound, false) {
                        viewModel.setRealSound(sound)
                        onDismiss()
                    }
                }
                items(customMusic.size) { index ->
                    val item = customMusic[index]
                    SoundChoiceRow(
                        item.name,
                        synthSound == AmbientAudioSynth.SoundType.CUSTOM && index == selectedCustomIndex,
                        false
                    ) {
                        viewModel.selectCustomMusic(index)
                        if (synthSound != AmbientAudioSynth.SoundType.CUSTOM) {
                            viewModel.setSoundType(AmbientAudioSynth.SoundType.CUSTOM)
                        }
                        onDismiss()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
private fun SoundChoiceRow(label: String, selected: Boolean, icon: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Icon(if (icon) Icons.Default.GraphicEq else Icons.Default.MusicNote, contentDescription = null,
            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

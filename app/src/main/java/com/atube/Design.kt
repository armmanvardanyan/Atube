package com.atube

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Shared page hierarchy; colors follow the user's theme and contrast settings. */
@Composable
fun PageIntro(eyebrow: String, title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(eyebrow.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold)
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private data class Shortcut(val title: String, val icon: Int, val open: () -> Unit)

/** Actual destinations, available even when the optional tabs are hidden. */
@Composable
fun LibraryShortcuts() {
    val shortcuts = listOf(
        Shortcut("History", R.drawable.ic_history) { nav.push(Screen.History()) },
        Shortcut("Downloads", R.drawable.ic_download) { nav.push(Screen.Downloads) },
        Shortcut("Channels", R.drawable.ic_subscriptions) { nav.push(Screen.Channels) },
        Shortcut("Settings", R.drawable.ic_settings) { nav.push(Screen.Settings()) },
    )
    LazyRow(contentPadding = PaddingValues(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(shortcuts, key = { it.title }) { shortcut ->
            Column(Modifier.width(120.dp).clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = shortcut.open).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(painterResource(shortcut.icon), null, tint = MaterialTheme.colorScheme.primary)
                Text(shortcut.title, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
fun DiscoverHeader() {
    Column {
        PageIntro("YOUR DAILY PLAYLIST", "Find your next favorite.", "Fresh discoveries. Familiar channels. Your own pace.")
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable { nav.push(Screen.Search("")) }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(R.drawable.ic_search), null, tint = MaterialTheme.colorScheme.primary)
            Text("Search videos, music and channels", style = MaterialTheme.typography.bodyLarge)
        }
    }
}

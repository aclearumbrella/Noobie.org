package org.noobie.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.noobie.app.ui.theme.TextMain
import org.noobie.app.ui.theme.TextMuted

/** Placeholder for tabs that are planned but not built yet. */
@Composable
fun ComingSoonScreen(title: String, lines: List<String>, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            title,
            color = TextMain,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 8.dp),
        )
        Panel(Modifier.fillMaxWidth()) {
            Label("COMING NEXT")
            Spacer(Modifier.height(6.dp))
            lines.forEach { Text("• $it", color = TextMuted, fontSize = 15.sp, modifier = Modifier.padding(vertical = 3.dp)) }
        }
    }
}

package me.rerere.rikkahub.ui.components.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ramagro.ai.FarmEntry
import me.rerere.rikkahub.R

/** Secure typed destinations only. Home is already selected in the host, not a new chat. */
internal enum class HostFarmNavItem(val entry: FarmEntry?, val labelRes: Int) {
    Home(null, R.string.host_farm_nav_home),
    Reports(FarmEntry.SavedRecords, R.string.host_farm_nav_reports),
    Scan(FarmEntry.CropObservation, R.string.host_farm_nav_scan),
    Tools(FarmEntry.Tools, R.string.host_farm_nav_tools),
    Profile(FarmEntry.Profile, R.string.host_farm_nav_profile),
}

/**
 * Reusable visual foundation pending final design selection.
 * Parent composer owns IME/navigation-bar insets; this bar never adds a second inset.
 */
@Composable
internal fun HostFarmBottomNavigation(
    onFarmEntry: (FarmEntry) -> Unit,
    modifier: Modifier = Modifier,
    onHome: () -> Unit = {},
) {
    Surface(
        modifier = modifier.fillMaxWidth().testTag("host_farm_bottom_navigation"),
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 3.dp, vertical = 3.dp)
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HostFarmNavItem.entries.forEach { item ->
                val selected = item == HostFarmNavItem.Home
                val prominent = item == HostFarmNavItem.Scan
                val icon: ImageVector = when (item) {
                    HostFarmNavItem.Home -> Icons.Rounded.Home
                    HostFarmNavItem.Reports -> Icons.Rounded.Description
                    HostFarmNavItem.Scan -> Icons.Rounded.QrCodeScanner
                    HostFarmNavItem.Tools -> Icons.Rounded.Apps
                    HostFarmNavItem.Profile -> Icons.Rounded.Person
                }
                Column(
                    Modifier.weight(1f).heightIn(min = 60.dp).fillMaxHeight()
                        .clip(RoundedCornerShape(18.dp))
                        .selectable(selected = selected, role = Role.Tab,
                            onClick = { item.entry?.let(onFarmEntry) ?: onHome() })
                        .testTag("host_farm_nav_${item.name.lowercase()}")
                        .padding(horizontal = 1.dp, vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    val highlighted = selected || prominent
                    Box(
                        modifier = Modifier
                            .clip(if (prominent) CircleShape else RoundedCornerShape(999.dp))
                            .background(if (highlighted) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .padding(horizontal = if (prominent) 7.dp else 9.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, contentDescription = null,
                            modifier = Modifier.size(if (prominent) 23.dp else 21.dp),
                            tint = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(2.dp))
                    // Wrap at narrow widths or increased system text size rather than clipping.
                    Text(stringResource(item.labelRes),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

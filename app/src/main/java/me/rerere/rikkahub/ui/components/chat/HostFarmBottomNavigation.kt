package me.rerere.rikkahub.ui.components.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ramagro.ai.FarmEntry
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.theme.LocalDarkMode

/** Secure typed destinations only. Home is already selected in the host, not a new chat. */
internal enum class HostFarmNavItem(val entry: FarmEntry?, val labelRes: Int) {
    Home(null, R.string.host_farm_nav_home),
    Reports(FarmEntry.SavedRecords, R.string.host_farm_nav_reports),
    Scan(FarmEntry.CropObservation, R.string.host_farm_nav_scan),
    Tools(FarmEntry.Tools, R.string.host_farm_nav_tools),
    Profile(FarmEntry.Profile, R.string.host_farm_nav_profile),
}

/**
 * Approved translucent Home dock; no synthetic backdrop blur or new insets.
 * Parent composer owns IME/navigation-bar insets; this bar never adds a second inset.
 */
@Composable
internal fun HostFarmBottomNavigation(
    onFarmEntry: (FarmEntry) -> Unit,
    modifier: Modifier = Modifier,
    onHome: () -> Unit = {},
) {
    val darkGlass = LocalDarkMode.current
    val activeGreen = Color(0xFF9DE77B)
    Surface(
        modifier = modifier.fillMaxWidth().testTag("host_farm_bottom_navigation"),
        shape = RoundedCornerShape(26.dp),
        // Real alpha compositing lets the scrolling farm tools beneath remain faintly visible.
        color = if (darkGlass) Color(0xFF090B0A).copy(alpha = .79f) else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, if (darkGlass) Color(0xFF747975).copy(alpha = .64f) else MaterialTheme.colorScheme.outlineVariant),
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
                    val iconShape = if (prominent) CircleShape else RoundedCornerShape(999.dp)
                    val iconBackground = when {
                        !darkGlass -> Modifier.background(if (highlighted) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        prominent -> Modifier.background(Color(0xFFF4F6F4))
                        selected -> Modifier.background(Brush.radialGradient(listOf(activeGreen.copy(alpha = .24f), activeGreen.copy(alpha = .05f))))
                            .border(.7.dp, activeGreen.copy(alpha = .34f), iconShape)
                        else -> Modifier
                    }
                    val iconModifier = if (prominent) Modifier.size(35.dp)
                        else Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    Box(modifier = Modifier.clip(iconShape).then(iconBackground).then(iconModifier),
                        contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null,
                            modifier = Modifier.size(if (prominent) 23.dp else 21.dp),
                            tint = when {
                                darkGlass && prominent -> Color(0xFF101613)
                                darkGlass && selected -> activeGreen
                                darkGlass -> Color(0xFFD4D8D5)
                                highlighted -> MaterialTheme.colorScheme.onPrimaryContainer
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            })
                    }
                    Spacer(Modifier.height(2.dp))
                    // Wrap at narrow widths or increased system text size rather than clipping.
                    Text(stringResource(item.labelRes),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        color = when {
                            darkGlass && selected -> activeGreen
                            darkGlass -> Color(0xFFBBC0BC)
                            selected -> MaterialTheme.colorScheme.onSurface
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        })
                }
            }
        }
    }
}

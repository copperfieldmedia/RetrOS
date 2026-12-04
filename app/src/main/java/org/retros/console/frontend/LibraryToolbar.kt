package org.retros.console.frontend

import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.retros.console.theme.LocalTokens
import org.retros.console.theme.*

@Composable internal fun ActionControl(
    label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier,
    active: Boolean = false, enabled: Boolean = true, iconOnly: Boolean = false
) {
    val t = LocalTokens.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(t.radius.coerceAtMost(12.dp))
    Button(soundedAction(onClick), modifier.pressResponse(interaction).heightIn(min = 48.dp)
        .consoleFocusOutline(focused && enabled, shape)
        .then(if(enabled)Modifier.glassSurface(shape,if(active || focused)t.elevated else t.panel) else Modifier)
        .border(1.dp, if (active) t.accentText.copy(alpha=.66f) else t.border.copy(alpha=.75f), shape)
        .semantics { contentDescription = label; selected = active },
        enabled = enabled, shape = shape, interactionSource = interaction,
        contentPadding = PaddingValues(horizontal = if (iconOnly) 9.dp else 11.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = if (active) t.accentText else t.text)) {
        Icon(icon, null, Modifier.size(20.dp).iconResponse(focused))
        if (!iconOnly) {
            Spacer(Modifier.width(8.dp))
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable internal fun LibraryToolbar(
    system: String, favourites: Boolean, sort: String, layout: String,
    chooseSystem: () -> Unit, toggleFavourites: () -> Unit, changeSort: () -> Unit,
    changeLayout: () -> Unit, scrape: () -> Unit, trophies:Boolean, toggleTrophies:()->Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 665.dp
        val labels = maxWidth >= 820.dp
        val narrowFavourites=maxWidth<375.dp
        val narrowTrophies=maxWidth<395.dp
        val layoutIcon = if (layout == "Grid") Icons.Outlined.GridView else Icons.Outlined.ViewList
        val favouriteIcon = if (favourites) Icons.Outlined.Star else Icons.Outlined.StarBorder
        if (wide) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ActionControl(system, Icons.Outlined.SportsEsports, chooseSystem, Modifier.weight(1f))
            ActionControl("Sort: $sort", Icons.Outlined.Sort, changeSort, Modifier.weight(1f))
            ActionControl("Favourites", favouriteIcon, toggleFavourites, active = favourites,iconOnly=!labels)
            ActionControl("Achievements", Icons.Outlined.EmojiEvents, toggleTrophies,active=trophies,iconOnly=!labels)
            ActionControl(layout, layoutIcon, changeLayout)
            ActionControl("Scrape system", Icons.Outlined.ImageSearch, scrape)
        } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionControl(system, Icons.Outlined.SportsEsports, chooseSystem, Modifier.weight(1f))
                ActionControl("Sort: $sort", Icons.Outlined.Sort, changeSort, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionControl("Favourites", favouriteIcon, toggleFavourites, Modifier.weight(1f), active = favourites,iconOnly=narrowFavourites)
                ActionControl("Achievements", Icons.Outlined.EmojiEvents, toggleTrophies,Modifier.weight(1f),active=trophies,iconOnly=narrowTrophies)
                ActionControl(layout, layoutIcon, changeLayout)
                ActionControl("Scrape system", Icons.Outlined.ImageSearch, scrape, Modifier.width(48.dp), iconOnly = true)
            }
        }
    }
}

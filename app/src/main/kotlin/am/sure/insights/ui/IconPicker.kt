package am.sure.insights.ui

import am.sure.insights.design.*
import am.sure.insights.platform.LauncherIcon
import am.sure.insights.platform.LauncherIcons
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
fun IconPicker(icons: LauncherIcons) {
    var selected by remember { mutableStateOf<LauncherIcon?>(null) }
    val action = rememberAction()
    LaunchedEffect(icons) { action.submit({ icons.current() }) { selected = it } }
    Heading("App icon")
    Caption("Your launcher may take a moment to show the new icon.")
    action.Feedback()
    Group(Modifier.selectableGroup()) {
        LauncherIcon.entries.forEachIndexed { index, icon ->
            if (index > 0) RuleLine(76)
            val chosen = icon == selected
            Row(
                Modifier.fillMaxWidth().selectable(chosen, enabled = !action.busy, role = Role.RadioButton) {
                    action.submit({ icons.select(icon); icons.current() }) { selected = it }
                }.padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Image(painterResource(icon.image), null, Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)))
                Text(icon.name, Modifier.weight(1f))
                RadioButton(chosen, null)
            }
        }
    }
}

package am.sure.insights.ui

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.insights.R
import am.sure.insights.design.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
fun TagsPage(model: SureModel, client: SureClient) {
    val service = client.transactions
    var selected by remember { mutableStateOf<Label?>(null) }
    var edit by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    val action = rememberAction()
    Column {
        SectionHeader(model, "Tags") {
            Action("New tag", Icons.Default.Add) { selected = null; edit = true }
        }
        Page {
            action.Feedback()
            Remote(client, model.refreshId, fetch = { service.tags().sortedBy { it.name } }) { tags ->
                Records(tags, "No tags yet.", 68) { tag ->
                    Row(Modifier.fillMaxWidth().clickable { selected = tag }.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Tile(name = tag.name, color = categoryColor(tag.color, Ink.muted))
                        Text(tag.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Icon(Icons.Default.MoreVert, "Tag options", tint = Ink.muted)
                    }
                }
            }
        }
    }
    val tag = selected
    when {
        edit -> NameSheet(if (tag == null) "New tag" else "Rename tag", tag?.name.orEmpty(),
            { edit = false; selected = null }, { service.saveTag(it, tag?.id) }) {
            edit = false
            selected = null
            model.refresh()
        }
        delete && tag != null -> Confirm("Delete ${tag.name}?", "This removes the tag from Sure and all its transactions.",
            "Delete tag", { delete = false }) {
            delete = false
            selected = null
            action.submit({ service.deleteTag(tag.id) }) { model.refresh() }
        }
        tag != null -> Sheet(tag.name, { selected = null }) {
            MainButton("Rename") { edit = true }
            TextButton({ delete = true }) { Text("Delete tag", color = Ink.negative) }
        }
    }
}

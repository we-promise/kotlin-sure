package am.sure.insights.design

import androidx.compose.ui.res.stringResource
import am.sure.insights.R
import am.sure.core.api.Failure
import am.sure.core.api.Problem
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.*
import java.time.LocalDate


@Composable
fun Field(
    label: String, value: String, enabled: Boolean = true, keyboard: KeyboardType = KeyboardType.Text,
    secret: Boolean = false, done: (() -> Unit)? = null, multiline: Boolean = false, update: (String) -> Unit,
) {
    var revealed by remember { mutableStateOf(false) }
    if (secret) LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { revealed = false }
    OutlinedTextField(value, update, Modifier.fillMaxWidth(), enabled = enabled, label = { Text(label) },
        shape = RoundedCornerShape(15.dp), singleLine = !multiline, maxLines = if (multiline) 5 else 1,
        visualTransformation = if (secret && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (secret) KeyboardType.Password else keyboard,
            autoCorrectEnabled = !secret && keyboard == KeyboardType.Text,
            imeAction = if (done != null) ImeAction.Done else if (multiline) ImeAction.Default else ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(onDone = { if (enabled) done?.invoke() }),
        trailingIcon = if (secret) ({ TextButton(onClick = { revealed = !revealed }) {
            Text(if (revealed) stringResource(R.string.hide) else stringResource(R.string.show), style = MaterialTheme.typography.labelMedium)
        } }) else null)
}

/** Material dates are UTC midnights. Calendar dates must never cross a day in the device's zone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String, value: LocalDate, enabled: Boolean = true, change: (LocalDate) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val dayMillis = 86_400_000L
    MenuRow(label, value.shortDate(), enabled = enabled) { picking = true }
    if (picking) {
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = value.toEpochDay() * dayMillis,
            yearRange = minOf(1900, value.year)..maxOf(2100, value.year),
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(enabled = picker.selectedDateMillis != null, onClick = {
                    picker.selectedDateMillis?.let { change(LocalDate.ofEpochDay(Math.floorDiv(it, dayMillis))) }
                    picking = false
                }) { Text("Done") }
            },
            dismissButton = { TextButton({ picking = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(picker) }
    }
}

@Composable
fun SwitchLine(title: String, checked: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = change)
        .heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, Modifier.weight(1f))
        Switch(checked, null, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = Ink.text,
            checkedThumbColor = Ink.card, checkedBorderColor = Ink.text))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String, cancel: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = cancel, sheetState = sheet, containerColor = Ink.card) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp).padding(bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            content()
        }
    }
}

@Composable
fun <T> Picker(
    title: String, selected: String, options: List<T>, label: (T) -> String, clear: String? = null,
    onClear: () -> Unit = {}, enabled: Boolean = true, choose: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    MenuRow(title, selected.ifBlank { stringResource(R.string.choose) }, enabled = enabled) { open = true }
    if (open) {
        var query by remember { mutableStateOf("") }
        Sheet(title, { open = false }) {
            if (options.size > 8) Field(stringResource(R.string.search), query) { query = it }
            if (clear != null) TextButton(onClick = { onClear(); open = false }) { Text(clear) }
            val visible = options.filter { label(it).contains(query, ignoreCase = true) }
            if (visible.isEmpty()) Caption("No matches")
            visible.forEach {
                MenuRow(label(it), selected = selected == label(it)) { choose(it); open = false }
            }
        }
    }
}

class ActionState(
    private val scope: CoroutineScope,
    private val failed: (Problem) -> Unit = {},
) {
    var busy by mutableStateOf(false)
        private set
    var problem by mutableStateOf<Problem?>(null)
        private set

    fun <T> submit(work: suspend () -> T, success: (T) -> Unit) {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try {
                val value = withContext(Dispatchers.IO) { work() }
                success(value)
            } catch (error: Failure) {
                problem = error.problem
                failed(error.problem)
            } finally {
                busy = false
            }
        }
    }

    fun clear() { problem = null }
}

@Composable fun rememberAction(): ActionState {
    val scope = rememberCoroutineScope()
    return remember(scope) { ActionState(scope) }
}

@Composable fun ActionState.Feedback() {
    if (busy) Loading(1, "Saving")
    problem?.let { Notice(it) }
}

@Composable
fun <T> Remote(
    vararg keys: Any?, fetch: suspend () -> T, content: @Composable (T) -> Unit,
) {
    val action = key(keys.toList()) { rememberAction() }
    var result by remember(keys.toList()) { mutableStateOf<Result<T>?>(null) }
    fun load() = action.submit(fetch) { result = Result.success(it) }
    LaunchedEffect(action) { load() }
    val current = result
    val issue = action.problem
    when {
        current != null -> content(current.getOrThrow())
        issue != null -> Notice(issue, ::load)
        else -> Loading()
    }
}

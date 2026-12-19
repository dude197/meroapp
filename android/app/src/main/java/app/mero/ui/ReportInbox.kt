package app.mero.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.mero.model.Message
import app.mero.model.Report
import app.mero.ui.theme.MeroColors
import app.mero.ui.theme.MeroType
import kotlinx.coroutines.CancellationException

private val reasons = mapOf("spam" to "Спам", "inappropriate" to "Оскорбление или запрещённый контент",
    "fake" to "Обман", "other" to "Другое нарушение")

@Composable
internal fun ReportDialog(message: Message, vm: MeroViewModel, dismiss: () -> Unit) {
    var reason by remember { mutableStateOf("") }
    val context = LocalContext.current
    ActionDialog("Пожаловаться на сообщение", "Отправить", reason.isNotEmpty(), dismiss, {
        vm.report(message.id, reason)
        Toast.makeText(context, "Жалоба отправлена модератору", Toast.LENGTH_SHORT).show()
    }) { busy ->
        Text(message.text, maxLines = 3, color = MeroColors.SecondaryText)
        reasons.forEach { (key, title) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .selectable(reason == key, enabled = !busy, role = Role.RadioButton, onClick = { reason = key }),
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(reason == key, null)
                Text(title, Modifier.padding(start = 10.dp))
            }
        }
    }
}

@Composable
internal fun ReportInbox(vm: MeroViewModel, modifier: Modifier, back: () -> Unit) {
    BackHandler(onBack = back)
    var reports by remember { mutableStateOf(emptyList<Report>()) }
    var selected by remember { mutableStateOf<Report?>(null) }
    var hide by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(reload) {
        loading = true
        failed = false
        try {
            reports = vm.reports()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    Column(modifier.fillMaxSize().padding(horizontal = 16.dp).statusBarsPadding()) {
        ScreenHeader("Жалобы", back)
        TextButton({ reload++ }, enabled = !loading) { Text("Обновить") }
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            failed -> Text("Не удалось загрузить жалобы", color = MeroColors.Danger)
            reports.isEmpty() -> Text("Новых жалоб нет", color = MeroColors.SecondaryText)
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(reports, key = { it.id }) { report ->
                    val msg = report.message
                    Surface(shape = MaterialTheme.shapes.large, color = MeroColors.Surface) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(reasons[report.reason] ?: report.reason, style = MeroType.PanelTitle)
                            Text(msg?.text ?: report.onEventId ?: report.onUserId ?: "Сообщение недоступно")
                            report.comment?.let { Text(it, color = MeroColors.SecondaryText) }
                            if (msg != null && !msg.isHidden) {
                                MeroTextButton("Скрыть сообщение", { hide = true; selected = report }, MeroColors.Danger)
                            }
                            MeroTextButton("Закрыть жалобу", { hide = false; selected = report }, MeroColors.Event)
                        }
                    }
                }
            }
        }
    }
    selected?.let { item ->
        ActionDialog(if (hide) "Скрыть сообщение?" else "Закрыть жалобу?", "Подтвердить", true,
            { selected = null }, { vm.resolve(item, hide); reload++ }) {
            Text(if (hide) "Сообщение скроется для участников. Жалоба будет закрыта."
                else "Автор жалобы получит уведомление о рассмотрении.")
        }
    }
}

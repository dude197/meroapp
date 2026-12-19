package app.mero.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.mero.BuildConfig
import app.mero.api.ApiException
import app.mero.ui.theme.MeroColors
import app.mero.ui.theme.MeroType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val support = "egor.filimonov2005@yandex.ru"

@Composable
private fun InfoLink(label: String, page: String) {
    val context = LocalContext.current
    MeroTextButton(label, {
        val intent = if (page == "support") Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$support"))
            else Intent(Intent.ACTION_VIEW, Uri.parse("${BuildConfig.API_BASE_URL}/legal/$page"))
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Не удалось открыть ссылку. Поддержка — $support", Toast.LENGTH_LONG).show()
        }
    }, MeroColors.Event)
}

@Composable
private fun Agreement(text: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null)
        Text(text, Modifier.padding(start = 12.dp), style = MeroType.ListTitle)
    }
}

@Composable
internal fun RegistrationTerms(accepted: Boolean, consent: Boolean, accept: (Boolean) -> Unit, agree: (Boolean) -> Unit) {
    InfoLink("Правила Mero", "terms")
    Agreement("Принимаю правила Mero", accepted, accept)
    InfoLink("Политика конфиденциальности", "privacy")
    InfoLink("Текст согласия на обработку данных", "consent")
    Agreement("Даю согласие на обработку персональных данных", consent, agree)
}

@Composable
internal fun AccountControls(vm: MeroViewModel) {
    var deleting by remember { mutableStateOf(false) }
    Column(Modifier.padding(16.dp)) {
        Text("Помощь и документы", style = MeroType.PanelTitle)
        InfoLink("Правила Mero", "terms")
        InfoLink("Политика конфиденциальности", "privacy")
        InfoLink("Согласие на обработку данных", "consent")
        Text("Чтобы пожаловаться, нажмите на чужое сообщение в чате. По другим вопросам напишите нам.",
            color = MeroColors.SecondaryText, style = MeroType.ListTitle)
        InfoLink(support, "support")
        MeroDividerLine()
        MeroTextButton("Удалить аккаунт", { deleting = true }, MeroColors.Danger)
    }
    if (deleting) {
        var password by remember { mutableStateOf("") }
        ActionDialog("Удалить аккаунт?", "Удалить навсегда", password.isNotBlank(),
            { deleting = false }, { vm.deleteAccount(password) }) { busy ->
            Text("Ваш профиль будет обезличен. Сообщения, отзывы и избранное удалятся. Восстановить их нельзя. Для подтверждения введите пароль.")
            if (!busy) PasswordField(password, { password = it })
        }
    }
}

@Composable
internal fun ActionDialog(
    title: String, action: String, enabled: Boolean, dismiss: () -> Unit,
    submit: suspend () -> Unit, content: @Composable (Boolean) -> Unit,
) {
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) dismiss() },
        containerColor = MeroColors.Surface,
        title = { Text(title, style = MeroType.ScreenTitle) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                content(busy)
                error?.let { Text(it, color = MeroColors.Danger) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = enabled && !busy, onClick = {
                if (busy) return@TextButton
                busy = true
                error = null
                scope.launch {
                    try {
                        submit()
                        dismiss()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = (e as? ApiException)?.message ?: "Не удалось связаться с сервером. Повторите попытку."
                    } finally {
                        busy = false
                    }
                }
            }) { Text(action) }
        },
        dismissButton = { TextButton(dismiss, enabled = !busy) { Text("Отмена", color = MeroColors.SecondaryText) } }
    )
}

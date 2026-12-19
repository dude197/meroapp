package app.mero.ui

import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.rememberModalBottomSheetState
import app.mero.R
import app.mero.ui.theme.MeroType
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.mero.ui.theme.MeroColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    viewModel: MeroViewModel,
    state: MeroUiState,
    initialLogin: Boolean,
    onCreateAccount: () -> Unit,
) {
    var showLogin by rememberSaveable { mutableStateOf(initialLogin) }

    WelcomeScreen(onLogin = { showLogin = true }, onCreateAccount = onCreateAccount, loginOpen = showLogin)

    if (showLogin) {
        ModalBottomSheet(
            onDismissRequest = { showLogin = false; viewModel.clearError() },
            containerColor = MeroColors.Background,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            DarkSheetSystemBars()
            LoginForm(viewModel, state)
        }
    }
}

@Composable
private fun LoginForm(viewModel: MeroViewModel, state: MeroUiState) {
    var phone by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var recovering by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var changed by rememberSaveable { mutableStateOf(false) }
    if (recovering) {
        RecoveryForm(viewModel, phone, { phone = it }) {
            recovering = false
            changed = it
        }
        return
    }
    FormColumn(title = "Вход в Mero", error = error ?: state.error) {
        if (changed) Text("Пароль изменён. Войдите с новым паролем.")
        PhoneField(phone) { phone = it; error = null; viewModel.clearError() }
        PasswordField(password, { password = it; error = null; viewModel.clearError() }, ImeAction.Done)
        MeroPrimaryButton(
            text = if (state.loading) "Входим…" else "Войти",
            onClick = {
                val number = normalizePhone(phone)
                when {
                    number == null -> error = "Введите 10 цифр или полный номер с +7 или 8"
                    password.isEmpty() -> error = "Введите пароль"
                    else -> viewModel.login(number, password)
                }
            },
            enabled = !state.loading,
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
        )
        // The development server returns a test code. Production has no SMS transport yet.
        if (app.mero.BuildConfig.DEBUG && !state.loading) MeroTextButton("Забыли пароль?", {
            password = ""
            error = null
            viewModel.clearError()
            recovering = true
        }, MeroColors.Event)
    }
}

internal fun phoneInput(previous: String, raw: String): String {
    val value = raw.filterNot { it.isWhitespace() || it in "()-" }
    if (value.isEmpty() || value == "+") return value
    val digits = value.removePrefix("+")
    if (digits.any { it !in '0'..'9' }) return previous
    if (value.startsWith("+") && !value.startsWith("+7")) return previous
    val limit = if (digits.first() in "78") 11 else 10
    // Reject overflow instead of silently turning an invalid paste into another phone number.
    return if (digits.length <= limit) value else previous
}

@Composable
internal fun PhoneField(phone: String, onChange: (String) -> Unit) {
    AuthField(
        value = phone,
        onChange = { onChange(phoneInput(phone, it)) },
        label = "Номер телефона",
        hint = "+7 900 000-00-00",
        keyboardType = KeyboardType.Phone,
        visualTransformation = RegistrationPhoneVisualTransformation,
    )
}

@Composable
private fun RecoveryForm(
    viewModel: MeroViewModel,
    phone: String,
    onPhone: (String) -> Unit,
    onExit: (Boolean) -> Unit,
) {
    var requested by rememberSaveable { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val target = requested
    FormColumn("Восстановление пароля", error) {
        if (target == null) {
            PhoneField(phone) { onPhone(it); error = null }
        } else {
            Text("Введите код для $target. Код действует 10 минут.")
            AuthField(code, { code = it.filter { digit -> digit in '0'..'9' }.take(6); error = null }, "Код из 6 цифр", KeyboardType.Number)
            PasswordField(password, { password = it; error = null }, ImeAction.Done, "Новый пароль")
        }
        MeroPrimaryButton(
            text = if (target == null) "Получить код" else "Изменить пароль",
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val number = target ?: normalizePhone(phone)
                when {
                    number == null -> error = "Проверьте номер телефона"
                    target != null && code.length != 6 -> error = "Введите 6 цифр кода"
                    target != null && password.length < 6 -> error = "Введите не менее 6 символов"
                    else -> scope.launch {
                        busy = true
                        error = null
                        try {
                            if (target == null) {
                                viewModel.requestPasswordReset(number)
                                requested = number
                            } else {
                                viewModel.resetPassword(target, code, password)
                                onPhone(target)
                                onExit(true)
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: app.mero.api.ApiException) {
                            error = e.message
                        } catch (_: Exception) {
                            error = "Не удалось связаться с сервером"
                        } finally {
                            busy = false
                        }
                    }
                }
            },
        )
        if (!busy) {
            if (target != null) MeroTextButton("Запросить другой код", {
                requested = null
                code = ""
                error = null
            })
            MeroTextButton("Вернуться ко входу", { onExit(false) })
        }
    }
}

@Composable
private fun FormColumn(
    title: String,
    error: String?,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(title, style = MeroType.EventTitle, color = MeroColors.Text)
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
        content()
    }
}

@Composable
internal fun AuthField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    prefix: (@Composable () -> Unit)? = null,
    hint: String? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        prefix = prefix,
        placeholder = hint?.let { { Text(it, color = MeroColors.SecondaryText) } },
        visualTransformation = visualTransformation,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        colors = fieldColors(),
    )
}

@Composable
internal fun PasswordField(
    value: String,
    onChange: (String) -> Unit,
    imeAction: ImeAction = ImeAction.Next,
    label: String = "Пароль",
) {
    var visible by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        trailingIcon = {
            if (value.isEmpty()) {
                MeroTextButton("Вставить", {
                    val text = clipboard.getText()?.text?.trimEnd('\r', '\n')
                    when {
                        text.isNullOrEmpty() -> Toast.makeText(context, "В буфере Android нет текста", Toast.LENGTH_SHORT).show()
                        '\n' in text || '\r' in text -> Toast.makeText(context, "Скопируйте только пароль в одну строку", Toast.LENGTH_SHORT).show()
                        else -> {
                            visible = false
                            onChange(text)
                        }
                    }
                }, MeroColors.Event)
            } else IconButton(onClick = { visible = !visible }) {
                Icon(painterResource(if (visible) R.drawable.ic_eye_off else R.drawable.ic_eye),
                    if (visible) "Скрыть пароль" else "Показать пароль",
                    tint = if (visible) MeroColors.Event else MeroColors.SecondaryText)
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        colors = fieldColors(),
    )
}

@Composable
internal fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MeroColors.Surface,
    unfocusedContainerColor = MeroColors.Surface,
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MeroColors.ControlOutline.copy(alpha = 0.6f),
    focusedLabelColor = MaterialTheme.colorScheme.primary,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    cursorColor = MaterialTheme.colorScheme.primary,
)

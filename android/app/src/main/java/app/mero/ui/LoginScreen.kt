package app.mero.ui

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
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

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MeroColors.Background)
            .safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        ) {
            MeroWordmark()
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "Все события рядом",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Концерты, лекции, выставки и экскурсии — на одной карте города",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(12.dp))
            MeroPrimaryButton(
                text = "Войти",
                onClick = { showLogin = true },
                modifier = Modifier.fillMaxWidth(),
            )
            MeroSecondaryButton(
                text = "Создать аккаунт",
                onClick = onCreateAccount,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Для участия, избранного и чатов нужен аккаунт",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }

    if (showLogin) {
        ModalBottomSheet(
            onDismissRequest = { showLogin = false; viewModel.clearError() },
            containerColor = MeroColors.Background,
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
    FormColumn(title = "Вход", error = error ?: state.error) {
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
            modifier = Modifier.fillMaxWidth(),
        )
        if (!state.loading) MeroTextButton("Забыли пароль?", {
            password = ""
            error = null
            viewModel.clearError()
            recovering = true
        })
    }
}

@Composable
internal fun PhoneField(phone: String, onChange: (String) -> Unit) {
    AuthField(
        value = phone,
        onChange = { raw -> onChange(raw.filterNot { it.isWhitespace() || it in "()-" }) },
        label = "Телефон (+7 или 8)",
        keyboardType = KeyboardType.Phone,
        visualTransformation = if (phone.length <= 10 && phone.all { it in '0'..'9' }) {
            RegistrationPhoneVisualTransformation
        } else VisualTransformation.None,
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
            AuthField(code, { code = it.filter(Char::isDigit); error = null }, "Код из 6 цифр", KeyboardType.Number)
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
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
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
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        prefix = prefix,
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
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        trailingIcon = {
            androidx.compose.material3.TextButton(onClick = { visible = !visible }) {
                Text(if (visible) "Скрыть" else "Показать")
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
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    focusedLabelColor = MaterialTheme.colorScheme.primary,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    cursorColor = MaterialTheme.colorScheme.primary,
)

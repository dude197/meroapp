package app.mero.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mero.ui.theme.MeroColors
import app.mero.ui.theme.MeroType

@Composable
fun RegistrationScreen(
    viewModel: MeroViewModel,
    state: MeroUiState,
    onBack: () -> Unit,
) {
    var firstName by rememberSaveable { mutableStateOf("") }
    var lastName by rememberSaveable { mutableStateOf("") }
    var city by rememberSaveable { mutableStateOf("Москва") }
    var age by rememberSaveable { mutableStateOf<Int?>(null) }
    var phone by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var validationMessage by rememberSaveable { mutableStateOf<String?>(null) }

    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MeroColors.Background)
            .safeDrawingPadding()
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Вернуться ко входу",
                    tint = MeroColors.Event,
                )
            }
            Text(
                text = "Регистрация",
                style = MeroType.ScreenTitle,
                color = MeroColors.Text,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MeroWordmark(maxSize = 48.sp)
                Text(
                    text = "Создать аккаунт",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MeroColors.Text,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "Сохраняйте события, записывайтесь и общайтесь с участниками.",
                    style = MeroType.Body,
                    color = MeroColors.SecondaryText,
                    textAlign = TextAlign.Center,
                )
                validationMessage?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                }
                state.error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                }
                AuthField(firstName, { firstName = it; validationMessage = null }, "Имя")
                AuthField(lastName, { lastName = it; validationMessage = null }, "Фамилия")
                AuthField(city, { city = it; validationMessage = null }, "Город")
                AgeField(age = age, onAgeChange = { age = it; validationMessage = null })
                AuthField(
                    value = phone,
                    onChange = {
                        phone = it.filter { char -> char.isDigit() || char in "+()- " }.take(18)
                        validationMessage = null
                    },
                    label = "Телефон",
                    keyboardType = KeyboardType.Phone,
                )
                PasswordField(password, { password = it; validationMessage = null }, ImeAction.Done)
                MeroPrimaryButton(
                    text = if (state.loading) "Создаём аккаунт…" else "Зарегистрироваться",
                    onClick = {
                        validationMessage = when {
                            firstName.isBlank() -> "Введите имя"
                            age == null -> "Выберите возраст"
                            !isValidRegistrationPhone(phone) -> "Введите телефон: +7 (999) 123-45-67"
                            password.length < 6 -> "Пароль должен быть не менее 6 символов"
                            else -> null
                        }
                        if (validationMessage == null) {
                            viewModel.register(phone, password, firstName, lastName, city, age)
                        }
                    },
                    enabled = !state.loading,
                    modifier = Modifier.fillMaxWidth(),
                )
                MeroTextButton(
                    text = "Уже есть аккаунт? Войти",
                    onClick = onBack,
                    color = MeroColors.Event,
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AgeField(age: Int?, onAgeChange: (Int) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    LaunchedEffect(expanded, age) {
        if (expanded) {
            val itemHeight = with(density) { 48.dp.roundToPx() }
            scrollState.scrollTo((((age ?: 25) - 16).coerceAtLeast(0)) * itemHeight)
        }
    }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = Modifier.fillMaxWidth(),
    ) {
        OutlinedTextField(
            value = age?.toString().orEmpty(),
            onValueChange = {},
            readOnly = true,
            label = { Text("Возраст") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            shape = RoundedCornerShape(16.dp),
            colors = fieldColors(),
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            scrollState = scrollState,
            modifier = Modifier.heightIn(max = 320.dp),
        ) {
            (14..120).forEach { value ->
                DropdownMenuItem(
                    text = { Text("$value") },
                    onClick = {
                        onAgeChange(value)
                        expanded = false
                    },
                )
            }
        }
    }
}

internal fun isValidRegistrationPhone(raw: String): Boolean {
    val digits = raw.filter { it.isDigit() }
    return digits.length == 11 && (digits.startsWith("7") || digits.startsWith("8"))
}

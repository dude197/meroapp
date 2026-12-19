package app.mero.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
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
    onLogin: () -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(1) }
    var accepted by rememberSaveable { mutableStateOf(false) }
    var consent by rememberSaveable { mutableStateOf(false) }
    var firstName by rememberSaveable { mutableStateOf("") }
    var lastName by rememberSaveable { mutableStateOf("") }
    var city by rememberSaveable { mutableStateOf("Москва") }
    var age by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordConfirmation by rememberSaveable { mutableStateOf("") }
    var validationMessage by rememberSaveable { mutableStateOf<String?>(null) }

    val navigateBack: () -> Unit = {
        if (step > 1) {
            viewModel.clearError()
            step--
            validationMessage = null
        } else {
            onBack()
        }
    }
    BackHandler(onBack = navigateBack)

    fun validateCurrentStep(): Boolean {
        validationMessage = when (step) {
            1 -> if (firstName.isBlank()) "Введите имя" else null
            2 -> when {
                !isValidRegistrationAge(age) -> "Возраст должен быть от 14 до 120 лет"
                !isValidRegistrationPhone(phone) -> "Введите 10 цифр или полный номер с +7 или 8"
                else -> null
            }
            else -> when {
                password.length < 6 -> "Пароль должен быть не менее 6 символов"
                password != passwordConfirmation -> "Пароли не совпадают"
                !accepted || !consent -> "Ознакомьтесь с правилами и подтвердите согласие"
                else -> null
            }
        }
        return validationMessage == null
    }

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
            IconButton(onClick = navigateBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = if (step > 1) "Предыдущий шаг" else "Вернуться ко входу",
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
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                MeroWordmark(maxSize = 36.sp)
                Text(
                    text = "Шаг $step из 3",
                    style = MeroType.Caption,
                    color = MeroColors.Event,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    repeat(3) { index ->
                        Box(
                            Modifier.weight(1f).height(4.dp).background(
                                if (index < step) MeroColors.Event else MeroColors.Divider,
                                RoundedCornerShape(2.dp),
                            ),
                        )
                    }
                }
                Text(
                    text = when (step) {
                        1 -> "Личные данные"
                        2 -> "Возраст и телефон"
                        else -> "Создайте пароль"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MeroColors.Text,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = when (step) {
                        1 -> "Укажите, как к вам обращаться в Mero."
                        2 -> "Номер нужен для входа, возраст — для подбора событий."
                        else -> "Используйте не менее 6 символов и повторите пароль."
                    },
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

                when (step) {
                    1 -> {
                        AuthField(firstName, { firstName = it; validationMessage = null }, "Имя")
                        AuthField(lastName, { lastName = it; validationMessage = null }, "Фамилия")
                        AuthField(city, { city = it; validationMessage = null }, "Город")
                    }
                    2 -> {
                        AuthField(
                            value = age,
                            onChange = {
                                age = it.filter { char -> char.isDigit() }.take(3)
                                validationMessage = null
                            },
                            label = "Возраст",
                            keyboardType = KeyboardType.Number,
                        )
                        PhoneField(phone) {
                            phone = it
                            validationMessage = null
                        }
                    }
                    else -> {
                        PasswordField(password, { password = it; validationMessage = null }, ImeAction.Next)
                        PasswordField(
                            value = passwordConfirmation,
                            onChange = { passwordConfirmation = it; validationMessage = null },
                            imeAction = ImeAction.Done,
                            label = "Повторите пароль",
                        )
                        RegistrationTerms(accepted, consent, { accepted = it; validationMessage = null },
                            { consent = it; validationMessage = null })
                    }
                }

                MeroPrimaryButton(
                    text = when {
                        state.loading -> "Создаём аккаунт…"
                        step < 3 -> "Продолжить"
                        else -> "Зарегистрироваться"
                    },
                    onClick = {
                        if (validateCurrentStep()) {
                            if (step < 3) {
                                step++
                                validationMessage = null
                            } else {
                                viewModel.register(normalizePhone(phone) ?: return@MeroPrimaryButton, password, firstName, lastName, city, age.toIntOrNull())
                            }
                        }
                    },
                    enabled = !state.loading,
                    modifier = Modifier.fillMaxWidth(),
                )
                MeroTextButton(
                    text = "Уже есть аккаунт? Войти",
                    onClick = onLogin,
                    color = MeroColors.Event,
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

internal object RegistrationPhoneVisualTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val prefix = when {
            raw.startsWith("+") -> raw.take(2)
            raw.length == 11 && raw.first() in "78" -> raw.take(1)
            else -> ""
        }
        val formatted = buildString {
            append(prefix)
            if (prefix.isNotEmpty() && raw.length > prefix.length) append(' ')
            append(formatRegistrationPhone(raw.drop(prefix.length)))
        }
        val offsets = IntArray(raw.length + 1)
        var count = 0
        formatted.forEachIndexed { index, c -> if (c != ' ' && c != '-') offsets[++count] = index + 1 }
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = offsets[offset]
            override fun transformedToOriginal(offset: Int) = offsets.indexOfLast { it <= offset }
        }
        return TransformedText(AnnotatedString(formatted), mapping)
    }
}

internal fun formatRegistrationPhone(raw: String): String = buildString {
    raw.filter { it.isDigit() }.take(10).forEachIndexed { index, char ->
        when (index) {
            3 -> append(' ')
            6, 8 -> append('-')
        }
        append(char)
    }
}

internal fun isValidRegistrationAge(raw: String): Boolean =
    raw.toIntOrNull()?.let { it in 14..120 } == true

internal fun normalizePhone(raw: String): String? {
    val compact = raw.filterNot { it.isWhitespace() || it in "()-" }
    val local = when {
        compact.startsWith("+7") && compact.length == 12 -> compact.drop(2)
        compact.length == 11 && compact.first() in "78" -> compact.drop(1)
        compact.length == 10 -> compact
        else -> return null
    }
    return if (local.all { it in '0'..'9' }) "+7$local" else null
}

internal fun isValidRegistrationPhone(raw: String): Boolean = normalizePhone(raw) != null

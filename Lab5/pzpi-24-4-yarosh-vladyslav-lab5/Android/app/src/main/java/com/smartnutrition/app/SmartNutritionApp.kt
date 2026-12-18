package com.smartnutrition.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import com.smartnutrition.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.smartnutrition.app.navigation.AppNavHost
import com.smartnutrition.core.ui.theme.SmartNutritionTheme
import com.smartnutrition.data.local.db.SmartNutritionDatabase
import com.smartnutrition.data.sync.SyncScheduler
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.remote.ServerUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import com.smartnutrition.feature.catalog.CatalogScreen
import com.smartnutrition.feature.diary.DiaryScreen
import com.smartnutrition.feature.product.ProductScreen
import androidx.activity.compose.BackHandler
import java.time.LocalDate

@Composable
fun SmartNutritionApp() {
    val context = LocalContext.current.applicationContext
    val systemDarkTheme = isSystemInDarkTheme()
    // A manual choice lasts only until the system theme changes or the app is restarted.
    var manualDarkTheme by remember(systemDarkTheme) { mutableStateOf<Boolean?>(null) }
    val isDarkTheme = manualDarkTheme ?: systemDarkTheme
    val scope = rememberCoroutineScope()
    val sessionActive by NutritionApi.sessionActive.collectAsState()
    var currentUser by remember { mutableStateOf<ServerUser?>(null) }
    var checkingSession by remember { mutableStateOf(true) }
    var sessionError by remember { mutableStateOf<String?>(null) }
    var restoreAttempt by remember { mutableStateOf(0) }
    var signingOut by remember { mutableStateOf(false) }
    var logoutFailed by remember { mutableStateOf(false) }
    var offlineSession by remember { mutableStateOf(false) }
    var sessionDeadline by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(restoreAttempt) {
        checkingSession = true
        sessionError = null
        currentUser = null
        offlineSession = false
        sessionDeadline = null
        try {
            currentUser = NutritionApi.restoreSession(context)
            offlineSession = NutritionApi.isOfflineSession()
            sessionDeadline = NutritionApi.sessionExpiresAtMillis()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentUser = null
            // A 401 invalidates the stored token in NutritionApi. Network
            // failures keep the token, so the user can retry without logging in.
            if (e.message != "HTTP 401") {
                sessionError = "Не вдалося перевірити сесію. Перевірте підключення до сервера."
            }
        } finally {
            checkingSession = false
        }
    }

    LaunchedEffect(sessionActive) {
        if (!sessionActive) currentUser = null
    }

    // Recover Room operations if the process was interrupted before scheduling.
    LaunchedEffect(currentUser?.id, sessionActive, checkingSession, signingOut, offlineSession) {
        val ownerId = currentUser?.id ?: return@LaunchedEffect
        if (!sessionActive || checkingSession || signingOut) return@LaunchedEffect
        try {
            val head = SmartNutritionDatabase.getInstance(context).pendingDiaryOperationDao().first(ownerId)
            if (head != null && head.blockedReason == null) SyncScheduler.schedule(context, ownerId)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Manual sync remains available. */ }
    }

    fun signOut() {
        if (signingOut) return
        val ownerId = currentUser?.id
        signingOut = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { NutritionApi.logout() }
                ownerId?.let { SyncScheduler.cancel(context, it) }
                currentUser = null
                offlineSession = false
                sessionDeadline = null
                logoutFailed = false
                sessionError = null
                manualDarkTheme = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logoutFailed = true
                sessionError = "Не вдалося очистити збережену сесію. Повторіть спробу."
            } finally {
                signingOut = false
            }
        }
    }

    // Hide cached content when the verified token's local deadline is reached.
    LaunchedEffect(sessionDeadline, sessionActive, checkingSession) {
        val deadline = sessionDeadline ?: return@LaunchedEffect
        if (!sessionActive || checkingSession) return@LaunchedEffect
        while (true) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0L) {
                signOut()
                break
            }
            delay(minOf(remaining, 1000L))
        }
    }

    SmartNutritionTheme(darkTheme = isDarkTheme) {
        when {
            checkingSession || signingOut -> Surface(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            sessionError != null -> Surface(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                    contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(sessionError.orEmpty(), color = MaterialTheme.colorScheme.error)
                        Button(onClick = {
                            if (logoutFailed) signOut()
                            else { checkingSession = true; restoreAttempt++ }
                        }) {
                            Text("Повторити")
                        }
                        TextButton(onClick = { signOut() }) { Text("Вийти") }
                    }
                }
            }
            currentUser == null || !sessionActive -> AuthScreen(onAuthenticated = {
                currentUser = it
                offlineSession = false
                sessionDeadline = NutritionApi.sessionExpiresAtMillis()
            })
            offlineSession -> {
                val user = requireNotNull(currentUser)
                key(user.id) {
                    OfflineCatalogHost(
                        user = user,
                        onReconnect = { checkingSession = true; restoreAttempt++ },
                        onLogout = { signOut() }
                    )
                }
            }
            else -> {
                val user = requireNotNull(currentUser)
                key(user.id) {
                    AppNavHost(
                        isDarkTheme = isDarkTheme,
                        onToggleTheme = {
                            manualDarkTheme = !isDarkTheme
                        },
                        currentUser = user,
                        onLogout = { signOut() }
                    )
                }
            }
        }
    }
}

/** Offline cold start exposes only cached data and local queued creates, never network writes. */
@Composable
private fun OfflineCatalogHost(user: ServerUser, onReconnect: () -> Unit, onLogout: () -> Unit) {
    var selectedProduct by remember(user.id) { mutableStateOf<String?>(null) }
    var showDiary by remember(user.id) { mutableStateOf(false) }
    var diaryDate by remember(user.id) { mutableStateOf(LocalDate.now().toString()) }
    BackHandler(enabled = selectedProduct != null) { selectedProduct = null }
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Офлайн · Локальні дані", color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleMedium)
                Text(user.name, style = MaterialTheme.typography.bodyMedium)
                Text("Сеанс підтверджено раніше. Нові записи можна зберегти в черзі.",
                    style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onReconnect) { Text("Перевірити підключення") }
                    TextButton(onClick = onLogout) { Text("Вийти") }
                }
            }
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { showDiary = false; selectedProduct = null }, enabled = showDiary || selectedProduct != null) { Text("Каталог") }
                TextButton(onClick = { showDiary = true; selectedProduct = null }, enabled = !showDiary) { Text("Щоденник") }
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                val id = selectedProduct
                if (showDiary) {
                    DiaryScreen(ownerId = user.id, date = diaryDate, onDateChange = { diaryDate = it },
                        onAddMeal = {}, onNavigate = {}, offlineOnly = true)
                } else if (id == null) {
                    CatalogScreen(ownerId = user.id, onProductSelected = { selectedProduct = it },
                        onAddProduct = {}, onScanBarcode = {}, onScanLabel = {}, offlineOnly = true)
                } else {
                    ProductScreen(ownerId = user.id, productId = id,
                        diaryDate = diaryDate, initialMeal = "Сніданок",
                        onBack = { selectedProduct = null }, onAdded = { selectedProduct = null; showDiary = true },
                        onProductChanged = {}, onDeleted = {}, offlineOnly = true)
                }
            }
        }
    }
}

@Composable
private fun AuthScreen(onAuthenticated: (ServerUser) -> Unit) {
    val scope = rememberCoroutineScope()
    var registering by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var success by remember { mutableStateOf<String?>(null) }

    fun submit() {
        if (busy) return
        error = null
        success = null
        val createAccount = registering
        val enteredName = name.trim()
        val enteredEmail = email.trim()
        val enteredPassword = password
        if (enteredEmail.isBlank() || enteredPassword.isEmpty() || (createAccount && enteredName.isBlank())) {
            error = "Заповніть усі обов’язкові поля."
            return
        }
        if (enteredPassword.length > 128 || (createAccount && enteredName.length > 120)) {
            error = "Перевірте довжину введених даних."
            return
        }
        if (createAccount && enteredPassword.length < 8) {
            error = "Пароль має містити щонайменше 8 символів."
            return
        }
        if (createAccount && enteredPassword != confirmPassword) {
            error = "Паролі не збігаються."
            return
        }
        busy = true
        scope.launch {
            try {
                if (createAccount) {
                    NutritionApi.register(enteredName, enteredEmail, enteredPassword)
                    registering = false
                    password = ""
                    confirmPassword = ""
                    success = "Обліковий запис створено. Увійдіть, щоб продовжити."
                } else {
                    val user = NutritionApi.login(enteredEmail, enteredPassword)
                    password = ""
                    onAuthenticated(user)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = when (e.message) {
                    "HTTP 401" -> "Неправильна електронна пошта або пароль."
                    "HTTP 409" -> "Користувач з такою електронною поштою вже існує."
                    "HTTP 422" -> "Перевірте правильність введених даних."
                    else -> "Не вдалося виконати запит. Перевірте підключення до сервера."
                }
            } finally {
                busy = false
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val actionColor = if (dark) colors.primary else Color(0xFF047857)
    val actionTextColor = if (dark) colors.onPrimary else Color.White
    var passwordVisible by remember { mutableStateOf(false) }
    var confirmVisible by remember { mutableStateOf(false) }

    fun switchMode() {
        if (busy) return
        registering = !registering
        password = ""
        confirmPassword = ""
        passwordVisible = false
        confirmVisible = false
        error = null
        success = null
    }

    LaunchedEffect(registering) {
        passwordVisible = false
        confirmVisible = false
    }
    BackHandler(enabled = registering && !busy) { switchMode() }

    Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
        Box(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(R.drawable.smartnutrition_auth_logo),
                    contentDescription = "Логотип SmartNutrition",
                    modifier = Modifier.size(if (registering) 76.dp else 104.dp)
                        .clip(RoundedCornerShape(24.dp))
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "SmartNutrition",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.onBackground
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Ваш кулінарний простір",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondary,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(if (registering) 24.dp else 36.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            if (registering) "Створити обліковий запис" else "Вітаємо знову!",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = colors.onBackground,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            if (registering) "Заповніть дані для реєстрації."
                            else "Увійдіть до свого облікового запису.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondary,
                            textAlign = TextAlign.Center
                        )
                    }
                    error?.let { message ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = colors.errorContainer
                        ) {
                            Text(message, modifier = Modifier.padding(12.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onErrorContainer)
                        }
                    }
                    success?.let { message ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = colors.primary.copy(alpha = 0.12f)
                        ) {
                            Text(message, modifier = Modifier.padding(12.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = actionColor)
                        }
                    }
                    if (registering) {
                        AuthInput(
                            value = name, onValueChange = { name = it }, label = "Ім’я",
                            icon = Icons.Outlined.Person, enabled = !busy
                        )
                    }
                    AuthInput(
                        value = email, onValueChange = { email = it }, label = "Електронна пошта",
                        icon = Icons.Outlined.Email, keyboardType = KeyboardType.Email,
                        enabled = !busy
                    )
                    AuthInput(
                        value = password, onValueChange = { password = it }, label = "Пароль",
                        icon = Icons.Outlined.Lock, keyboardType = KeyboardType.Password,
                        enabled = !busy, isPassword = true, visible = passwordVisible,
                        onToggleVisibility = { passwordVisible = !passwordVisible }
                    )
                    if (registering) {
                        AuthInput(
                            value = confirmPassword, onValueChange = { confirmPassword = it },
                            label = "Повторіть пароль", icon = Icons.Outlined.Lock,
                            keyboardType = KeyboardType.Password, enabled = !busy,
                            isPassword = true, visible = confirmVisible,
                            onToggleVisibility = { confirmVisible = !confirmVisible }
                        )
                        Text(
                            "Пароль має містити щонайменше 8 символів.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondary
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Button(
                        onClick = { submit() }, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = actionColor, contentColor = actionTextColor
                        )
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp), strokeWidth = 2.dp,
                                color = colors.onSurface.copy(alpha = 0.65f)
                            )
                            Text("  Зачекайте…", fontWeight = FontWeight.SemiBold)
                        } else {
                            Text(if (registering) "Зареєструватися" else "Увійти",
                                fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    if (registering) "Вже маєте обліковий запис?" else "Ще не маєте облікового запису?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.secondary,
                    textAlign = TextAlign.Center
                )
                TextButton(onClick = { switchMode() }, enabled = !busy) {
                    Text(if (registering) "Увійти" else "Зареєструватися",
                        color = if (busy) colors.onSurface.copy(alpha = 0.38f) else actionColor,
                        fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun AuthInput(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    visible: Boolean = false,
    onToggleVisibility: () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        leadingIcon = { Icon(icon, contentDescription = null, tint = colors.secondary) },
        trailingIcon = if (isPassword) {
            {
                IconButton(onClick = onToggleVisibility, enabled = enabled) {
                    Icon(
                        imageVector = if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = if (visible) "Приховати пароль" else "Показати пароль"
                    )
                }
            }
        } else null,
        visualTransformation = if (isPassword && !visible) PasswordVisualTransformation()
            else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.surfaceVariant,
            unfocusedContainerColor = colors.surfaceVariant,
            disabledContainerColor = colors.surfaceVariant,
            focusedBorderColor = colors.primary,
            unfocusedBorderColor = colors.outline,
            focusedLabelColor = colors.primary,
            unfocusedLabelColor = colors.secondary
        )
    )
}

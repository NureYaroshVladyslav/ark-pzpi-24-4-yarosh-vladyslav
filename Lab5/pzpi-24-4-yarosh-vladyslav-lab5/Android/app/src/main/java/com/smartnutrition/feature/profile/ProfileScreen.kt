package com.smartnutrition.feature.profile

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Surface
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Switch
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.smartnutrition.core.ui.components.ScreenTitle
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.remote.ServerUser
import com.smartnutrition.data.remote.ServerSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.math.BigDecimal

@Composable
fun ProfileScreen(
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onOpenHistory: () -> Unit,
    currentUser: ServerUser,
    onLogout: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var avatarBusy by remember(currentUser.id) { mutableStateOf(true) }
    var confirmLogout by remember { mutableStateOf(false) }
    var expandedSection by rememberSaveable(currentUser.id) { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var apiStatus by remember { mutableStateOf<Boolean?>(null) }
    var settingsStatus by remember { mutableStateOf<Boolean?>(null) }
    var period by rememberSaveable { mutableStateOf(30) }
    var exporting by remember { mutableStateOf(false) }
    var pendingFile by rememberSaveable { mutableStateOf<String?>(null) }
    var exportMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var exportError by rememberSaveable { mutableStateOf(false) }
    val exportBusy = exporting || pendingFile != null

    // Keep form state separate for each account. Never use local defaults as server data.
    var savedSettings by remember(currentUser.id) { mutableStateOf<ServerSettings?>(null) }
    var caloriesText by remember(currentUser.id) { mutableStateOf("") }
    var proteinText by remember(currentUser.id) { mutableStateOf("") }
    var carbsText by remember(currentUser.id) { mutableStateOf("") }
    var fatText by remember(currentUser.id) { mutableStateOf("") }
    var settingsBusy by remember(currentUser.id) { mutableStateOf(true) }
    var settingsMessage by remember(currentUser.id) { mutableStateOf<String?>(null) }
    var settingsError by remember(currentUser.id) { mutableStateOf(false) }

    fun applyServerSettings(value: ServerSettings) {
        savedSettings = value
        caloriesText = formatSettingsNumber(value.calories)
        proteinText = formatSettingsNumber(value.protein)
        carbsText = formatSettingsNumber(value.carbs)
        fatText = formatSettingsNumber(value.fat)
    }

    suspend fun loadSettings() {
        settingsBusy = true
        settingsMessage = null
        settingsError = false
        try {
            applyServerSettings(NutritionApi.getSettings())
            settingsMessage = "Налаштування отримано з сервера."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            settingsMessage = "Не вдалося отримати налаштування. Повторіть спробу."
            settingsError = true
        } finally {
            settingsBusy = false
        }
    }

    LaunchedEffect(currentUser.id) {
        loadSettings()
    }

    fun refreshSettings() {
        if (settingsBusy) return
        settingsBusy = true
        scope.launch { loadSettings() }
    }

    fun saveSettings() {
        if (settingsBusy || savedSettings == null) return
        val values = listOf(caloriesText, proteinText, carbsText, fatText).map {
            it.trim().replace(',', '.').toDoubleOrNull()
        }
        if (values.any { it == null || !it.isFinite() }) {
            settingsMessage = "Перевірте числові значення всіх полів."
            settingsError = true
            return
        }
        val value = ServerSettings(
            calories = requireNotNull(values[0]),
            protein = requireNotNull(values[1]),
            carbs = requireNotNull(values[2]),
            fat = requireNotNull(values[3])
        )
        // Server validates the allowed values; this check is not nutritional advice.
        settingsBusy = true
        settingsMessage = null
        settingsError = false
        scope.launch {
            try {
                applyServerSettings(NutritionApi.updateSettings(value))
                settingsMessage = "Налаштування успішно збережено."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                settingsMessage = if (e.message == "HTTP 422") {
                    "Сервер відхилив значення. Перевірте введені дані."
                } else {
                    "Не вдалося підтвердити збереження. Перевірте підключення та оновіть налаштування."
                }
                settingsError = true
            } finally {
                settingsBusy = false
            }
        }
    }

    // Download first, then ask Android where to save. This avoids creating an
    // empty user document when the server is unavailable.
    fun finishExport(uri: Uri?) {
        val name = pendingFile
        pendingFile = null
        val cached = name?.let { File(context.cacheDir, it) }
        if (uri == null) {
            cached?.delete()
            exportMessage = "Збереження скасовано."
            exportError = false
            return
        }
        if (cached == null || !cached.isFile) {
            exportMessage = "Тимчасовий файл недоступний. Повторіть експорт."
            exportError = true
            return
        }
        exporting = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri, "wt")
                        ?: throw IOException("Cannot open destination")
                    output.use { stream -> cached.inputStream().use { it.copyTo(stream) } }
                }
                exportMessage = "Файл успішно збережено."
                exportError = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                exportMessage = "Не вдалося записати файл. Перевірте місце збереження."
                exportError = true
            } finally {
                cached.delete()
                exporting = false
            }
        }
    }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        finishExport(uri)
    }
    val jsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        finishExport(uri)
    }

    fun startExport(format: String) {
        if (exporting || pendingFile != null) return
        exporting = true
        exportMessage = null
        exportError = false
        val end = if (period == 0) null else LocalDate.now()
        val start = end?.minusDays(period.toLong() - 1)
        val filename = "smartnutrition-${start ?: "all"}-${end ?: "all"}.$format"
        scope.launch {
            var cached: File? = null
            try {
                val bytes = NutritionApi.exportData(format, start?.toString(), end?.toString())
                val prepared = withContext(Dispatchers.IO) {
                    val file = File.createTempFile("sn-export-", ".$format", context.cacheDir)
                    try {
                        file.writeBytes(bytes)
                        file
                    } catch (e: Exception) {
                        file.delete()
                        throw e
                    }
                }
                cached = prepared
                pendingFile = prepared.name
                if (format == "csv") csvLauncher.launch(filename) else jsonLauncher.launch(filename)
            } catch (e: CancellationException) {
                cached?.delete()
                pendingFile = null
                throw e
            } catch (e: Exception) {
                cached?.delete()
                pendingFile = null
                exportMessage = "Не вдалося підготувати експорт. Перевірте Backend та повторіть спробу."
                exportError = true
            } finally {
                exporting = false
            }
        }
    }

    fun checkConnection() {
        if (checking) return
        checking = true
        apiStatus = null
        settingsStatus = null
        scope.launch {
            try {
                apiStatus = NutritionApi.checkHealth()
                if (apiStatus == true) {
                    try {
                        NutritionApi.checkSettings()
                        settingsStatus = true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        settingsStatus = false
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                apiStatus = false
            } finally {
                checking = false
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    if (confirmLogout) {
        AlertDialog(onDismissRequest = { confirmLogout = false },
            title = { Text("Вийти з облікового запису?") },
            text = { Text("Для повторного входу знадобиться підключення до сервера.") },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Скасувати") } },
            confirmButton = { TextButton(onClick = { confirmLogout = false; onLogout() }) {
                Text("Вийти", color = colors.error)
            } })
    }
    // A regular scrollable column keeps the avatar picker and export launchers composed.
    Column(
        Modifier.fillMaxSize().background(colors.background)
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ScreenTitle("Профіль", "Налаштування SmartNutrition")
        ProfileAvatarCard(currentUser, onBusyChange = { avatarBusy = it })
        ProfileSectionLabel("Зовнішній вигляд")
        ProfilePanel {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ProfileRowIcon(if (isDarkTheme) Icons.Outlined.DarkMode else Icons.Outlined.LightMode)
                Text(
                    text = if (isDarkTheme) "Темна тема" else "Світла тема",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Switch(checked = isDarkTheme, onCheckedChange = { if (it != isDarkTheme) onToggleTheme() })
            }
        }
        ProfileSectionLabel("Налаштування та дані")
        ProfileExpandableRow(Icons.Outlined.Tune, "Налаштування облікового запису", "Збережені параметри сервера",
            expanded = expandedSection == "settings",
            onClick = { expandedSection = if (expandedSection == "settings") null else "settings" }) {
            Text("Значення облікового запису зі спільного сервера Web та Android. Це налаштування, а не рекомендації щодо харчування.",
                style = MaterialTheme.typography.bodySmall, color = colors.secondary)
            if (savedSettings != null) {
                SettingsNumberField("Калорії (ккал)", caloriesText, !settingsBusy) { caloriesText = it }
                SettingsNumberField("Білки (г)", proteinText, !settingsBusy) { proteinText = it }
                SettingsNumberField("Вуглеводи (г)", carbsText, !settingsBusy) { carbsText = it }
                SettingsNumberField("Жири (г)", fatText, !settingsBusy) { fatText = it }
                Button(onClick = { saveSettings() }, enabled = !settingsBusy,
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Text("Зберегти налаштування")
                }
            }
            OutlinedButton(onClick = { refreshSettings() }, enabled = !settingsBusy,
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text("Оновити з сервера") }
            if (settingsBusy) Text("Очікуємо відповідь сервера…", style = MaterialTheme.typography.bodySmall)
            settingsMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                color = if (settingsError) colors.error else colors.primary) }
        }
        ProfileExpandableRow(Icons.Outlined.CloudSync, "Дані та підключення", "API та офлайн-синхронізація",
            expanded = expandedSection == "connection",
            onClick = { expandedSection = if (expandedSection == "connection") null else "connection" }) {
            Text("Web та Android використовують спільний сервер FastAPI / PostgreSQL. Android зберігає каталог і щоденник локально у Room та синхронізує відкладені зміни щоденника після відновлення зв’язку. Інші серверні функції потребують підключення.",
                style = MaterialTheme.typography.bodySmall, color = colors.secondary)
            Button(onClick = { checkConnection() }, enabled = !checking,
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Outlined.Sync, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (checking) "Перевірка…" else "Перевірити API")
            }
            val status = when (apiStatus) {
                true -> "API працює успішно!"
                false -> "API недоступний. Перевірте підключення."
                null -> if (checking) "Перевіряємо сервер…" else "Підключення ще не перевірено."
            }
            Text(status, style = MaterialTheme.typography.bodySmall, color = when (apiStatus) {
                true -> colors.primary
                false -> colors.error
                null -> colors.secondary
            })
            settingsStatus?.let { available ->
                Text(if (available) "Налаштування сервера доступні." else "Не вдалося отримати налаштування сервера.",
                    style = MaterialTheme.typography.bodySmall, color = if (available) colors.primary else colors.error)
            }
        }
        ProfileMenuRow(Icons.Outlined.History, "Історія та статистика", "Переглянути записи", onClick = onOpenHistory)
        ProfileExpandableRow(Icons.Outlined.FileDownload, "Експорт даних", "CSV та JSON",
            expanded = expandedSection == "export",
            onClick = { expandedSection = if (expandedSection == "export") null else "export" }) {
            Text("Виберіть період. JSON також містить каталог продуктів.", style = MaterialTheme.typography.bodySmall,
                color = colors.secondary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(7, 30, 90, 0).forEach { days ->
                    FilterChip(selected = period == days, onClick = { period = days }, enabled = !exportBusy,
                        modifier = Modifier.weight(1f), label = { Text(if (days == 0) "Усі" else "$days дн.", maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = colors.primary.copy(alpha = 0.16f),
                            selectedLabelColor = colors.onSurface))
                }
            }
            Button(onClick = { startExport("csv") }, enabled = !exportBusy,
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text("Завантажити CSV") }
            OutlinedButton(onClick = { startExport("json") }, enabled = !exportBusy,
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text("Завантажити JSON") }
            if (exportBusy) Text("Підготовка або збереження файлу…", style = MaterialTheme.typography.bodySmall)
            exportMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                color = if (exportError) colors.error else colors.primary) }
        }
        OutlinedButton(onClick = { confirmLogout = true }, enabled = !exportBusy && !settingsBusy && !avatarBusy,
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, if (!exportBusy && !settingsBusy && !avatarBusy) colors.error else colors.outline),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error)) {
            Icon(Icons.AutoMirrored.Outlined.ExitToApp, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Вийти з облікового запису")
        }
        Text("SmartNutrition", modifier = Modifier.align(Alignment.CenterHorizontally),
            style = MaterialTheme.typography.bodySmall, color = colors.secondary)
    }
}

@Composable
private fun profilePanelColor(): Color {
    val colors = MaterialTheme.colorScheme
    return if (colors.background.luminance() > 0.5f) Color(0xFFF4F6F8) else colors.surfaceVariant
}

@Composable
internal fun ProfilePanel(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        color = profilePanelColor(), contentColor = colors.onSurface) {
        Column(Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun ProfileSectionLabel(label: String) {
    Text(label, modifier = Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold)
}

@Composable
private fun ProfileRowIcon(icon: ImageVector) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.size(40.dp), shape = RoundedCornerShape(10.dp), color = colors.primary.copy(alpha = 0.14f)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = colors.primary, modifier = Modifier.size(21.dp))
        }
    }
}

@Composable
private fun ProfileRowContent(icon: ImageVector, title: String, subtitle: String, trailing: ImageVector) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ProfileRowIcon(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.secondary)
        }
        Icon(trailing, null, tint = colors.secondary, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun ProfileMenuRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        color = profilePanelColor(), contentColor = MaterialTheme.colorScheme.onSurface) {
        ProfileRowContent(icon, title, subtitle, Icons.Outlined.ChevronRight)
    }
}

@Composable
private fun ProfileExpandableRow(icon: ImageVector, title: String, subtitle: String,
                                 expanded: Boolean, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        color = profilePanelColor(), contentColor = colors.onSurface) {
        Column {
            Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), color = Color.Transparent) {
                ProfileRowContent(icon, title, subtitle,
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ChevronRight)
            }
            if (expanded) {
                HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = colors.outline.copy(alpha = 0.2f))
                Column(Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
            }
        }
    }
}

private fun formatSettingsNumber(value: Double): String =
    BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

@Composable
private fun SettingsNumberField(
    label: String,
    value: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    )
}

package com.smartnutrition.feature.scanner

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.view.Surface
import java.io.File
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.remote.OcrRequestException
import com.smartnutrition.data.remote.ServerLabelDraft
import com.smartnutrition.domain.model.ValueSource
import com.smartnutrition.feature.catalog.CategorySelector
import com.smartnutrition.feature.catalog.rememberProductCategories
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val barcodePattern = Regex("(?:[0-9]{8}|[0-9]{12}|[0-9]{13}|[0-9]{14})")

@Composable
fun ScannerScreen(
    onBack: () -> Unit,
    onSearchManually: () -> Unit,
    onProductFound: (String) -> Unit,
    initialMode: String = "Штрихкод"
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by rememberSaveable { mutableStateOf(initialMode) }
    var barcode by rememberSaveable { mutableStateOf("") }
    var cameraOpen by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    val latestOnProductFound by rememberUpdatedState(onProductFound)
    // OCR text is a temporary editable draft, never written to the catalog.
    var ocrText by remember { mutableStateOf<String?>(null) }
    var selectingPhoto by remember { mutableStateOf(false) }
    var productDraft by remember { mutableStateOf<ServerLabelDraft?>(null) }
    var reviewed by remember { mutableStateOf(false) }
    var showRawText by remember { mutableStateOf(false) }
    var loadingLabelMessage by remember { mutableStateOf("Розпізнаємо текст на сервері…") }
    val categories = rememberProductCategories()

    fun updateDraft(value: ServerLabelDraft) {
        productDraft = value
        reviewed = false
        message = null
    }

    fun parseCurrentText() {
        val text = ocrText ?: return
        if (loading || cameraOpen || selectingPhoto) return
        if (text.isBlank() || text.length > 20000) {
            isError = true
            message = "Перевірте текст етикетки (від 1 до 20000 символів)."
            return
        }
        loading = true
        reviewed = false
        message = null
        loadingLabelMessage = "Заповнюємо чернетку продукту…"
        scope.launch {
            try {
                val selectedCategory = productDraft?.category
                val parsed = NutritionApi.parseLabel(text)
                productDraft = if (selectedCategory == null) parsed else parsed.copy(category = selectedCategory)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                isError = true
                message = if (e is OcrRequestException) e.message else "Не вдалося обробити текст. Спробуйте ще раз або заповніть поля вручну."
                if (productDraft == null) productDraft = ServerLabelDraft()
            } finally {
                loading = false
            }
        }
    }

    fun saveLabelProduct() {
        val draft = productDraft ?: return
        if (loading || cameraOpen || selectingPhoto || !reviewed) return
        draft.validationError()?.let {
            isError = true
            message = it
            return
        }
        loading = true
        loadingLabelMessage = "Зберігаємо продукт…"
        message = null
        scope.launch {
            try {
                val product = NutritionApi.createLabelProduct(draft, ValueSource.reviewedDraft(draft.hasParsedValues))
                productDraft = null
                ocrText = null
                reviewed = false
                latestOnProductFound(product.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                isError = true
                message = if (e is OcrRequestException) e.message else "Не вдалося підтвердити збереження. Перевірте каталог перед повторною спробою."
            } finally {
                loading = false
            }
        }
    }

    fun recognize(uri: Uri, temporaryFile: File? = null) {
        if (loading || mode != "Етикетка") {
            temporaryFile?.delete()
            return
        }
        cameraOpen = false
        loading = true
        message = null
        isError = false
        ocrText = null
        showRawText = false
        productDraft = null
        reviewed = false
        loadingLabelMessage = "Розпізнаємо текст на сервері…"
        val job = scope.launch {
            try {
                val result = NutritionApi.recognizeLabel(context, uri)
                ocrText = result.text
                loadingLabelMessage = "Заповнюємо чернетку продукту…"
                try {
                    productDraft = NutritionApi.parseLabel(result.text)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    productDraft = ServerLabelDraft()
                    isError = true
                    message = if (e is OcrRequestException) e.message else "Текст отримано, але не вдалося заповнити поля. Спробуйте ще раз або введіть їх вручну."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: OcrRequestException) {
                isError = true
                message = e.message ?: "Не вдалося розпізнати текст."
            } catch (e: Exception) {
                isError = true
                message = if (!NutritionApi.hasSession()) {
                    "Сеанс завершено. Увійдіть до облікового запису повторно."
                } else {
                    "Не вдалося обробити фото. Перевірте підключення до API та спробуйте ще раз."
                }
            } finally {
                loading = false
            }
        }
        job.invokeOnCompletion { temporaryFile?.delete() }
    }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        selectingPhoto = false
        if (uri != null && mode == "Етикетка") recognize(uri)
    }

    fun lookup(value: String) {
        if (loading) return
        val code = value.trim()
        cameraOpen = false
        barcode = code
        if (!barcodePattern.matches(code)) {
            message = "Введіть штрихкод із 8, 12, 13 або 14 цифр."
            isError = true
            return
        }
        loading = true
        message = null
        isError = false
        scope.launch {
            try {
                val product = NutritionApi.getProductByBarcode(code)
                if (product == null) {
                    message = "Продукт із таким штрихкодом не знайдено у вашому каталозі."
                    isError = false
                } else {
                    latestOnProductFound(product.id)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                isError = true
                message = if (!NutritionApi.hasSession()) {
                    "Сеанс завершено. Увійдіть до облікового запису повторно."
                } else {
                    "Не вдалося виконати пошук. Перевірте підключення до API та спробуйте ще раз."
                }
            } finally {
                loading = false
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && mode in listOf("Штрихкод", "Етикетка") && !loading) {
            cameraOpen = true
            message = null
        } else if (!granted) {
            cameraOpen = false
            isError = true
            message = if (mode == "Етикетка") {
                "Немає дозволу на камеру. Дозвольте доступ у налаштуваннях Android або виберіть фото з галереї."
            } else {
                "Немає дозволу на камеру. Дозвольте доступ у налаштуваннях Android або введіть штрихкод вручну."
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
            }
            Text("Сканування продукту", style = MaterialTheme.typography.headlineMedium)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Штрихкод", "Ручний пошук", "Етикетка").forEach { option ->
                FilterChip(
                    selected = mode == option,
                    enabled = !loading && !selectingPhoto,
                    onClick = {
                        mode = option
                        cameraOpen = false
                        message = null
                        isError = false
                        ocrText = null
                        showRawText = false
                        productDraft = null
                        reviewed = false
                    },
                    label = { Text(option) }
                )
            }
        }
        if (mode == "Штрихкод") {
            if (cameraOpen) {
                CameraBarcodePreview(
                    onDetected = { code ->
                        if (cameraOpen && !loading) lookup(code)
                    },
                    onError = { error ->
                        cameraOpen = false
                        isError = true
                        message = error
                    }
                )
                OutlinedButton(onClick = { cameraOpen = false }, modifier = Modifier.fillMaxWidth()) {
                    Text("Зупинити камеру")
                }
            } else {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Сканування камерою", style = MaterialTheme.typography.titleMedium)
                        Text("Наведіть камеру на штрихкод продукту. Пошук виконується у вашому каталозі SmartNutrition.")
                        Button(
                            enabled = !loading,
                            onClick = {
                                message = null
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                    cameraOpen = true
                                } else {
                                    permissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Увімкнути камеру") }
                    }
                }
            }
            OutlinedTextField(
                value = barcode,
                onValueChange = { value ->
                    barcode = value.filter { it in '0'..'9' }.take(14)
                    message = null
                },
                label = { Text("Штрихкод вручну") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                enabled = !loading,
                singleLine = true
            )
            Button(
                onClick = { lookup(barcode) },
                enabled = !loading && barcode.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (loading) "Шукаємо…" else "Знайти за штрихкодом") }
            if (loading) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.height(24.dp))
                    Text("Отримуємо дані з сервера…")
                }
            }
            message?.let {
                Text(it, color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            }
            OutlinedButton(onClick = onSearchManually, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                Text("Відкрити каталог")
            }
        } else if (mode == "Ручний пошук") {
            Text("Знайдіть продукт за назвою в каталозі.")
            Button(onClick = onSearchManually, modifier = Modifier.fillMaxWidth()) { Text("Відкрити каталог") }
        } else {
            Text("Розпізнавання тексту з етикетки", style = MaterialTheme.typography.titleMedium)
            Text("Зробіть чітке фото етикетки або виберіть його з галереї. Зображення буде надіслано до SmartNutrition API для розпізнавання тексту.")
            if (cameraOpen) {
                LabelCameraPreview(
                    onPhoto = { photo -> recognize(Uri.fromFile(photo), photo) },
                    onError = { error ->
                        cameraOpen = false
                        isError = true
                        message = error
                    }
                )
                OutlinedButton(onClick = { cameraOpen = false }, modifier = Modifier.fillMaxWidth()) {
                    Text("Закрити камеру")
                }
            } else {
                Button(
                    enabled = !loading && !selectingPhoto,
                    onClick = {
                        message = null
                        isError = false
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                            cameraOpen = true
                        } else {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    }, modifier = Modifier.fillMaxWidth()
                ) { Text("Зробити фото етикетки") }
                OutlinedButton(
                    enabled = !loading && !selectingPhoto,
                    onClick = {
                        message = null
                        isError = false
                        selectingPhoto = true
                        try {
                            photoPicker.launch("image/*")
                        } catch (e: Exception) {
                            selectingPhoto = false
                            isError = true
                            message = "Не вдалося відкрити вибір фото."
                        }
                    }, modifier = Modifier.fillMaxWidth()
                ) { Text("Вибрати фото з галереї") }
            }
            if (loading) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.height(24.dp))
                    Text(loadingLabelMessage)
                }
            }
            message?.let { Text(it, color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
            ocrText?.let { draft ->
                OutlinedButton(
                    onClick = { showRawText = !showRawText },
                    enabled = !loading && !cameraOpen && !selectingPhoto,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (showRawText) "Приховати розпізнаний текст" else "Переглянути розпізнаний текст") }
                if (showRawText) Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Розпізнаний текст", style = MaterialTheme.typography.titleMedium)
                        Text("Перевірте текст за оригіналом. OCR може помилятися, особливо на дрібних або нечітких написах.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { ocrText = it; reviewed = false },
                            label = { Text("Текст етикетки") },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 360.dp),
                            enabled = !loading && !cameraOpen && !selectingPhoto,
                            minLines = 5
                        )
                        Text("Після редагування тексту можна повторно заповнити чернетку. Це замінить попередні поля.", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(
                            onClick = { parseCurrentText() }, enabled = !loading && !cameraOpen && !selectingPhoto && draft.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Повторно заповнити поля") }
                        OutlinedButton(
                            onClick = { ocrText = null; productDraft = null; reviewed = false; showRawText = false; message = null },
                            enabled = !loading && !cameraOpen && !selectingPhoto,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Очистити текст") }
                    }
                }
            }
            productDraft?.let { draft ->
                val editable = !loading && !cameraOpen && !selectingPhoto
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Чернетка продукту", style = MaterialTheme.typography.titleMedium)
                        Text("Перевірте всі дані за етикеткою. Нерозпізнані поля заповніть вручну. Порожні числові поля не вважаються нулями.")
                        LabelDraftField("Назва продукту", draft.name, editable) { updateDraft(draft.copy(name = it)) }
                        LabelDraftField("Бренд (за бажанням)", draft.brand, editable) { updateDraft(draft.copy(brand = it)) }
                        LabelDraftField("Штрихкод (за бажанням)", draft.barcode, editable, KeyboardType.Number) { updateDraft(draft.copy(barcode = it.filter { c -> c in '0'..'9' }.take(14))) }
                        Text("Категорія", style = MaterialTheme.typography.titleSmall)
                        CategorySelector(draft.category, { if (it != null) updateDraft(draft.copy(category = it)) }, categories, enabled = editable)
                        Text("Харчова цінність на 100 г", style = MaterialTheme.typography.titleSmall)
                        LabelDraftField("Калорії, ккал", draft.calories, editable, KeyboardType.Decimal) { updateDraft(draft.copy(calories = it)) }
                        LabelDraftField("Білки, г", draft.protein, editable, KeyboardType.Decimal) { updateDraft(draft.copy(protein = it)) }
                        LabelDraftField("Жири, г", draft.fat, editable, KeyboardType.Decimal) { updateDraft(draft.copy(fat = it)) }
                        LabelDraftField("Вуглеводи, г", draft.carbs, editable, KeyboardType.Decimal) { updateDraft(draft.copy(carbs = it)) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = reviewed, onCheckedChange = { reviewed = it; message = null }, enabled = editable)
                            Text("Я перевірив(-ла) дані за оригінальною етикеткою.")
                        }
                        message?.let { if (isError) Text(it, color = MaterialTheme.colorScheme.error) }
                        Button(onClick = { saveLabelProduct() }, enabled = editable && reviewed, modifier = Modifier.fillMaxWidth()) {
                            Text("Зберегти продукт у каталозі")
                        }
                        OutlinedButton(onClick = { productDraft = null; reviewed = false; showRawText = true; message = null }, enabled = editable, modifier = Modifier.fillMaxWidth()) {
                            Text("Скасувати чернетку")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LabelDraftField(
    label: String, value: String, enabled: Boolean,
    keyboard: KeyboardType = KeyboardType.Text, onValueChange: (String) -> Unit
) {
    OutlinedTextField(value = value, onValueChange = onValueChange,
        label = { Text(label) }, enabled = enabled, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard), modifier = Modifier.fillMaxWidth())
}

/** Full-resolution JPEG capture through the existing CameraX stack. */
@Composable
private fun LabelCameraPreview(onPhoto: (File) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val previewView = remember(context) {
        PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
    }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build() }
    val latestPhoto by rememberUpdatedState(onPhoto)
    val latestError by rememberUpdatedState(onError)
    var ready by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    val active = remember(context, lifecycleOwner, previewView, capture) { mutableStateOf(false) }

    DisposableEffect(context, lifecycleOwner, previewView, capture) {
        active.value = true
        var provider: ProcessCameraProvider? = null
        val preview = Preview.Builder().build()
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (active.value) {
                try {
                    provider = future.get()
                    preview.setSurfaceProvider(previewView.surfaceProvider)
                    requireNotNull(provider).bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                    ready = true
                } catch (e: Exception) {
                    if (active.value) latestError("Не вдалося відкрити камеру. Виберіть фото з галереї.")
                }
            }
        }, mainExecutor)
        onDispose {
            active.value = false
            provider?.unbind(preview, capture)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(16.dp))) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        }
        Text("Тримайте етикетку рівно, уникайте відблисків і розмиття.")
        Button(
            enabled = ready && !capturing,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                capturing = true
                val file = try {
                    File.createTempFile("label-ocr-", ".jpg", context.cacheDir)
                } catch (e: Exception) {
                    capturing = false
                    latestError("Не вдалося підготувати фото.")
                    return@Button
                }
                try {
                    capture.targetRotation = previewView.display?.rotation ?: Surface.ROTATION_0
                    capture.takePicture(
                        ImageCapture.OutputFileOptions.Builder(file).build(),
                        mainExecutor,
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                if (active.value) {
                                    capturing = false
                                    latestPhoto(file)
                                } else file.delete()
                            }
                            override fun onError(exception: ImageCaptureException) {
                                file.delete()
                                if (active.value) {
                                    capturing = false
                                    latestError("Не вдалося зробити фото. Спробуйте ще раз.")
                                }
                            }
                        }
                    )
                } catch (e: Exception) {
                    file.delete()
                    capturing = false
                    if (active.value) latestError("Не вдалося зробити фото. Спробуйте ще раз.")
                }
            }
        ) { Text(if (capturing) "Фотографуємо…" else "Сфотографувати й розпізнати") }
    }
}

@Composable
private fun CameraBarcodePreview(onDetected: (String) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val previewView = remember(context) {
        PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
    }
    val latestDetected by rememberUpdatedState(onDetected)
    val latestError by rememberUpdatedState(onError)
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }

    DisposableEffect(context, lifecycleOwner, previewView) {
        var active = true
        var delivered = false
        var provider: ProcessCameraProvider? = null
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(
                Barcode.FORMAT_EAN_8, Barcode.FORMAT_EAN_13,
                Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_ITF, Barcode.FORMAT_CODE_128
            ).build()
        )
        val preview = Preview.Builder().build()
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (active) {
                try {
                    provider = future.get()
                    preview.setSurfaceProvider(previewView.surfaceProvider)
                    analysis.setAnalyzer(mainExecutor) { frame ->
                        if (!active || delivered) {
                            frame.close()
                        } else {
                            analyzeFrame(frame, scanner, mainExecutor,
                                onDetected = { code ->
                                    if (active && !delivered) {
                                        delivered = true
                                        latestDetected(code)
                                    }
                                },
                                onError = {
                                    if (active && !delivered) {
                                        delivered = true
                                        latestError("Не вдалося розпізнати штрихкод. Спробуйте ще раз або введіть його вручну.")
                                    }
                                }
                            )
                        }
                    }
                    camera = requireNotNull(provider).bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                } catch (e: Exception) {
                    if (active) latestError("Не вдалося відкрити камеру. Ви можете ввести штрихкод вручну.")
                }
            }
        }, mainExecutor)
        onDispose {
            active = false
            analysis.clearAnalyzer()
            camera?.cameraControl?.enableTorch(false)
            provider?.unbind(preview, analysis)
            scanner.close()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(16.dp))) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        }
        Text("Наведіть камеру на штрихкод. Пошук розпочнеться автоматично.")
        if (camera?.cameraInfo?.hasFlashUnit() == true) {
            OutlinedButton(onClick = {
                val current = camera ?: return@OutlinedButton
                val next = !torchOn
                val result = current.cameraControl.enableTorch(next)
                result.addListener({
                    try { result.get(); torchOn = next } catch (_: Exception) { /* Keep the previous state. */ }
                }, mainExecutor)
            }, modifier = Modifier.fillMaxWidth()) {
                Text(if (torchOn) "Вимкнути ліхтарик" else "Увімкнути ліхтарик")
            }
        }
    }
}

@androidx.annotation.OptIn(markerClass = [ExperimentalGetImage::class])
private fun analyzeFrame(
    frame: ImageProxy,
    scanner: BarcodeScanner,
    executor: java.util.concurrent.Executor,
    onDetected: (String) -> Unit,
    onError: () -> Unit
) {
    val mediaImage = frame.image
    if (mediaImage == null) {
        frame.close()
        return
    }
    try {
        val image = InputImage.fromMediaImage(mediaImage, frame.imageInfo.rotationDegrees)
        scanner.process(image)
            .addOnSuccessListener(executor) { codes ->
                codes.firstNotNullOfOrNull { code -> code.rawValue?.takeIf { barcodePattern.matches(it) } }
                    ?.let(onDetected)
            }
            .addOnFailureListener(executor) { onError() }
            .addOnCompleteListener(executor) { frame.close() }
    } catch (e: Exception) {
        frame.close()
        onError()
    }
}

package com.smartnutrition.feature.scale

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.smartnutrition.core.ui.components.AppCard

internal data class BleDevice(val name: String, val address: String, val rssi: Int)
internal data class BleServiceInfo(val uuid: String, val characteristics: List<String>)

// Owned by the whole scale screen, not by a recyclable LazyColumn item.
@SuppressLint("MissingPermission")
internal class ScaleBleController(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    val permissions: Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    var devices by mutableStateOf<List<BleDevice>>(emptyList())
        private set
    var status by mutableStateOf("Пошук ще не розпочато")
        private set
    var scanning by mutableStateOf(false)
        private set
    var connecting by mutableStateOf(false)
        private set
    var connected by mutableStateOf(false)
        private set
    var selected by mutableStateOf<BleDevice?>(null)
        private set
    var services by mutableStateOf<List<BleServiceInfo>>(emptyList())
        private set

    var subscribed by mutableStateOf(false)
        private set
    var reading by mutableStateOf<ScaleBlePacket?>(null)
        private set
    var readingStatus by mutableStateOf("Показання BLE недоступні")
        private set
    private val readingTimeout = Runnable {
        reading = null
        readingStatus = "Немає нових показань BLE"
    }

    private var scanner: BluetoothLeScanner? = null
    private var scanCallback: ScanCallback? = null
    private var gatt: BluetoothGatt? = null
    private var disposed = false
    private val scanTimeout = Runnable { finishScan() }
    private val connectionTimeout = Runnable {
        if (connecting) closeConnection("Час очікування підключення вичерпано")
    }

    fun hasPermissions(): Boolean = permissions.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    fun permissionDenied() { status = "Дозвіл на Bluetooth не надано" }

    private fun adapter() = (context.getSystemService(Context.BLUETOOTH_SERVICE)
            as? BluetoothManager)?.adapter

    fun startScan() {
        if (disposed || scanning || connecting || connected) return
        if (!hasPermissions()) { permissionDenied(); return }
        try {
            val adapter = adapter()
            if (adapter == null) { status = "Bluetooth недоступний на цьому пристрої"; return }
            if (!adapter.isEnabled) { status = "Увімкніть Bluetooth"; return }
            val bleScanner = adapter.bluetoothLeScanner
            if (bleScanner == null) { status = "BLE-сканер недоступний"; return }
            devices = emptyList()
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    val source = this
                    main.post {
                        if (!disposed && scanCallback === source) {
                            try {
                                val device = BleDevice(result.scanRecord?.deviceName
                                    ?: "Невідомий пристрій", result.device.address, result.rssi)
                                devices = (devices.filterNot { it.address == device.address } + device)
                                    .sortedByDescending { it.rssi }
                            } catch (_: SecurityException) { stopScan(); permissionDenied() }
                        }
                    }
                }
                override fun onScanFailed(errorCode: Int) {
                    val source = this
                    main.post {
                        if (!disposed && scanCallback === source) {
                            stopScan()
                            status = "Помилка BLE-пошуку: $errorCode"
                        }
                    }
                }
            }
            scanner = bleScanner
            scanCallback = callback
            scanning = true
            status = "Пошук BLE-пристроїв…"
            bleScanner.startScan(callback)
            main.postDelayed(scanTimeout, 10_000L)
        } catch (_: SecurityException) {
            stopScan(); permissionDenied()
        } catch (_: Exception) {
            stopScan(); status = "Не вдалося розпочати пошук"
        }
    }

    private fun stopScan() {
        main.removeCallbacks(scanTimeout)
        val callback = scanCallback
        scanCallback = null
        scanning = false
        if (callback != null) runCatching { scanner?.stopScan(callback) }
        scanner = null
    }

    private fun finishScan() {
        if (!scanning) return
        stopScan()
        status = if (devices.isEmpty()) "BLE-пристроїв не знайдено"
        else "Знайдено пристроїв: ${devices.size}"
    }

    fun cancelScan() { stopScan(); status = "Пошук зупинено" }

    fun connect(device: BleDevice) {
        if (disposed || connecting || connected) return
        if (!hasPermissions()) { permissionDenied(); return }
        stopScan()
        try {
            val adapter = adapter()
            if (adapter == null || !adapter.isEnabled) { status = "Увімкніть Bluetooth"; return }
            selected = device
            services = emptyList()
            connecting = true
            status = "Підключення до ${device.name}…"
            val callback = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(source: BluetoothGatt, result: Int, newState: Int) {
                    main.post {
                        if (disposed || gatt !== source) return@post
                        when {
                            result != BluetoothGatt.GATT_SUCCESS -> closeConnection("Помилка підключення BLE: $result")
                            newState == BluetoothProfile.STATE_DISCONNECTED -> closeConnection("Пристрій відключено")
                            newState == BluetoothProfile.STATE_CONNECTED && connecting -> {
                                connected = true
                                status = "Підключено. Пошук GATT-сервісів…"
                                try {
                                    if (!source.discoverServices()) closeConnection("Не вдалося розпочати пошук GATT-сервісів")
                                } catch (_: Exception) { closeConnection("Не вдалося отримати GATT-сервіси") }
                            }
                        }
                    }
                }
                override fun onServicesDiscovered(source: BluetoothGatt, result: Int) {
                    main.post {
                        if (disposed || gatt !== source || !connecting) return@post
                        if (result != BluetoothGatt.GATT_SUCCESS) {
                            closeConnection("Помилка пошуку GATT-сервісів: $result")
                            return@post
                        }
                        try {
                            services = source.services.map { service ->
                                BleServiceInfo(service.uuid.toString(), service.characteristics.map { it.uuid.toString() })
                            }
                            val characteristic = source.getService(ScaleBleProtocol.serviceUuid)
                                ?.getCharacteristic(ScaleBleProtocol.massUuid)
                            if (characteristic == null ||
                                characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY == 0) {
                                main.removeCallbacks(connectionTimeout)
                                connecting = false
                                status = "Підключено. Протокол ваг SmartNutrition не знайдено"
                                return@post
                            }
                            val descriptor = characteristic.getDescriptor(ScaleBleProtocol.cccdUuid)
                            if (descriptor == null || !source.setCharacteristicNotification(characteristic, true)) {
                                closeConnection("Не вдалося налаштувати BLE-сповіщення")
                                return@post
                            }
                            status = "Підписка на показання ваг…"
                            val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                source.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
                            } else {
                                @Suppress("DEPRECATION")
                                descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                                @Suppress("DEPRECATION")
                                source.writeDescriptor(descriptor)
                            }
                            if (!started) closeConnection("Не вдалося розпочати підписку BLE")
                        } catch (_: Exception) { closeConnection("Не вдалося прочитати GATT-сервіси") }
                    }
                }

                override fun onDescriptorWrite(source: BluetoothGatt, descriptor: BluetoothGattDescriptor, result: Int) {
                    main.post {
                        if (disposed || gatt !== source || !connecting ||
                            descriptor.uuid != ScaleBleProtocol.cccdUuid || !isMassCharacteristic(descriptor.characteristic)) return@post
                        if (result != BluetoothGatt.GATT_SUCCESS) {
                            closeConnection("Помилка підписки BLE: $result")
                            return@post
                        }
                        main.removeCallbacks(connectionTimeout)
                        connecting = false
                        subscribed = true
                        status = "Підключено до ваг SmartNutrition"
                        readingStatus = "Очікування показань BLE…"
                        main.postDelayed(readingTimeout, 3_000L)
                    }
                }

                override fun onCharacteristicChanged(source: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
                    receivePacket(source, characteristic, value.copyOf())
                }

                @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
                override fun onCharacteristicChanged(source: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        characteristic.value?.let { receivePacket(source, characteristic, it.copyOf()) }
                    }
                }
            }
            gatt = adapter.getRemoteDevice(device.address).connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            if (gatt == null) { closeConnection("Не вдалося підключитися до пристрою"); return }
            main.postDelayed(connectionTimeout, 20_000L)
        } catch (_: SecurityException) {
            closeConnection("Немає дозволу на Bluetooth")
        } catch (_: Exception) {
            closeConnection("Не вдалося підключитися до пристрою")
        }
    }

    private fun isMassCharacteristic(characteristic: BluetoothGattCharacteristic): Boolean =
        characteristic.uuid == ScaleBleProtocol.massUuid &&
            characteristic.service?.uuid == ScaleBleProtocol.serviceUuid

    private fun receivePacket(source: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
        main.post {
            if (disposed || gatt !== source || !subscribed || !isMassCharacteristic(characteristic)) return@post
            val packet = ScaleBleProtocol.decode(value)
            reading = packet
            readingStatus = when {
                packet == null -> "Некоректний або непідтримуваний BLE-пакет"
                packet.grams == null -> "Датчик не надав коректних показань"
                !packet.stable -> "Показання нестабільні"
                else -> "Стабільні показання"
            }
            main.removeCallbacks(readingTimeout)
            main.postDelayed(readingTimeout, 3_000L)
        }
    }

    private fun closeConnection(message: String) {
        main.removeCallbacks(connectionTimeout)
        main.removeCallbacks(readingTimeout)
        subscribed = false
        reading = null
        readingStatus = "Показання BLE недоступні"
        val old = gatt
        gatt = null
        connecting = false
        connected = false
        selected = null
        services = emptyList()
        if (old != null) {
            runCatching { old.disconnect() }
            runCatching { old.close() }
        }
        status = message
    }

    fun disconnect() = closeConnection("Пристрій відключено")

    fun dispose() {
        disposed = true
        stopScan()
        closeConnection("Пристрій відключено")
    }
}

@Composable
internal fun rememberScaleBleController(ownerId: String? = null): ScaleBleController {
    val context = LocalContext.current.applicationContext
    val controller = remember(context, ownerId) { ScaleBleController(context) }
    DisposableEffect(controller) { onDispose { controller.dispose() } }
    return controller
}

@Composable
fun BleDiscoveryCard() {
    BleDiscoveryCard(rememberScaleBleController())
}

@Composable
internal fun BleDiscoveryCard(controller: ScaleBleController) {
    var showServices by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (controller.hasPermissions()) controller.startScan() else controller.permissionDenied()
    }
    AppCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Підключення через Bluetooth", style = MaterialTheme.typography.titleMedium)
            Text(controller.status, style = MaterialTheme.typography.bodyMedium)
            Button(onClick = {
                if (controller.hasPermissions()) controller.startScan() else launcher.launch(controller.permissions)
            }, enabled = !controller.scanning && !controller.connecting && !controller.connected,
                modifier = Modifier.fillMaxWidth()) { Text("Знайти BLE-пристрої") }
            if (controller.scanning) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                OutlinedButton(onClick = controller::cancelScan, modifier = Modifier.fillMaxWidth()) { Text("Зупинити пошук") }
            }
            if (controller.connecting) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (controller.connecting || controller.connected) {
                controller.selected?.let { Text(it.name) }
                OutlinedButton(onClick = { controller.disconnect(); showServices = false }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (controller.connecting) "Скасувати підключення" else "Відключити пристрій")
                }
            } else {
                controller.devices.forEach { device ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(device.name, style = MaterialTheme.typography.titleMedium)
                            Text(device.address)
                            Text("Сигнал: ${device.rssi} dBm")
                            OutlinedButton(onClick = { showServices = false; controller.connect(device) }, modifier = Modifier.fillMaxWidth()) {
                                Text("Підключити")
                            }
                        }
                    }
                }
            }
            if (controller.connected && !controller.connecting) {
                OutlinedButton(onClick = { showServices = !showServices }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (showServices) "Приховати GATT-сервіси" else "Переглянути GATT-сервіси")
                }
                if (showServices) {
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            controller.services.forEach { service ->
                                Text("Сервіс: ${service.uuid}", style = MaterialTheme.typography.bodySmall)
                                service.characteristics.forEach { uuid -> Text("Характеристика: $uuid", style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                }
            }
            Text(if (controller.subscribed) "BLE-сповіщення увімкнено. ${controller.readingStatus}"
                else "Показання доступні після підключення до сумісних ваг.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
    }
}

package com.example.sklad

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme { Surface(Modifier.fillMaxSize()) { App() } }
        }
    }
}

private val Green = Color(0xFF2E7D32)
private val Orange = Color(0xFFEF6C00)
private val Red = Color(0xFFC62828)

private fun fmt(d: Double) = if (d % 1.0 == 0.0) d.toLong().toString() else d.toString()

@Composable
fun App(vm: AppViewModel = viewModel()) {
    BackHandler(enabled = vm.screen != Screen.Login) { vm.back() }

    Box(Modifier.fillMaxSize().systemBarsPadding()) {
        when (vm.screen) {
            Screen.Login -> LoginScreen(vm)
            Screen.Orders -> OrdersScreen(vm)
            Screen.Scan -> ScanScreen(vm)
        }
        vm.message?.let { text ->
            Card(
                Modifier.align(Alignment.BottomCenter).padding(12.dp).fillMaxWidth()
                    .clickable { vm.message = null }
            ) { Text(text, Modifier.padding(16.dp)) }
        }
        if (vm.loading) CircularProgressIndicator(Modifier.align(Alignment.Center))
    }
}

@Composable
fun LoginScreen(vm: AppViewModel) {
    var url by remember { mutableStateOf("http://192.168.1.10/ut") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("Склад: вход в 1С", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(url, { url = it }, label = { Text("Адрес публикации базы") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(user, { user = it }, label = { Text("Пользователь") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(pass, { pass = it }, label = { Text("Пароль") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
        Button(onClick = { vm.login(url, user, pass) }, Modifier.fillMaxWidth()) { Text("Войти") }
    }
}

@Composable
fun OrdersScreen(vm: AppViewModel) {
    val picking = vm.mode == Mode.Picking
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = if (picking) 0 else 1) {
            Tab(selected = picking, onClick = { vm.switchMode(Mode.Picking) }, text = { Text("Сборка") })
            Tab(selected = !picking, onClick = { vm.switchMode(Mode.Receiving) }, text = { Text("Приёмка") })
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (picking) "Реализации к сборке" else "Заказы поставщикам",
                style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { vm.refreshOrders() }) { Text("Обновить") }
        }
        if (vm.orders.isEmpty() && !vm.loading) {
            Text(
                if (picking) "Нет документов к сборке" else "Нет заказов поставщикам",
                Modifier.padding(12.dp)
            )
        }
        LazyColumn(Modifier.weight(1f)) {
            items(vm.orders) { o ->
                Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                    .clickable { vm.openOrder(o.id) }) {
                    Column(Modifier.padding(12.dp)) {
                        Text("№${o.number} от ${o.date}", style = MaterialTheme.typography.titleMedium)
                        Text(o.supplier.orEmpty())
                        Text("Склад: ${o.warehouse.orEmpty()}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
fun ScanScreen(vm: AppViewModel) {
    val order = vm.order ?: return
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    LaunchedEffect(Unit) { if (!hasCamera) permissionLauncher.launch(Manifest.permission.CAMERA) }

    val orderKeys = order.lines.map { vm.lineKey(it) }.toSet()
    val extraKeys = vm.scanned.keys.filter { it !in orderKeys }

    var editKey by remember { mutableStateOf<String?>(null) }
    var editText by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        Text(
            if (vm.mode == Mode.Picking) "Сборка: реализация №${order.number}, ${order.supplier.orEmpty()}"
                else "Заказ №${order.number}: ${order.supplier.orEmpty()}",
            style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(12.dp)
        )
        Text(
            "Нажмите на строку, чтобы ввести количество вручную",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
        if (hasCamera) {
            CameraScanner(
                onCode = { code ->
                    if (vm.onScan(code)) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                },
                modifier = Modifier.fillMaxWidth().height(220.dp)
            )
        } else {
            Text("Нужен доступ к камере для сканирования", Modifier.padding(12.dp), color = Red)
        }

        LazyColumn(Modifier.weight(1f)) {
            items(order.lines) { l ->
                val key = vm.lineKey(l)
                val fact = vm.scanned[key] ?: 0.0
                val color = when {
                    fact == 0.0 -> MaterialTheme.colorScheme.onSurface
                    fact == l.quantity -> Green
                    fact < l.quantity -> Orange
                    else -> Red
                }
                Row(Modifier.fillMaxWidth()
                    .clickable { editKey = key; editText = fmt(vm.scanned[key] ?: 0.0) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(l.name)
                        if (!l.sku.isNullOrBlank()) Text(l.sku, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("${fmt(fact)} / ${fmt(l.quantity)}", color = color,
                        style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { vm.decrement(key) }, enabled = fact > 0) { Text("−") }
                }
                HorizontalDivider()
            }
            items(extraKeys) { key ->
                Row(Modifier.fillMaxWidth()
                    .clickable { editKey = key; editText = fmt(vm.scanned[key] ?: 0.0) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(vm.extraNames[key] ?: key, color = Red)
                        Text("вне заказа", style = MaterialTheme.typography.bodySmall, color = Red)
                    }
                    Text(fmt(vm.scanned[key] ?: 0.0), color = Red, style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { vm.decrement(key) }) { Text("−") }
                }
                HorizontalDivider()
            }
        }
        Button(onClick = { vm.send() }, Modifier.fillMaxWidth().padding(12.dp)) { Text(if (vm.mode == Mode.Picking) "Завершить сборку" else "Отправить в 1С") }
    }

    editKey?.let { key ->
        AlertDialog(
            onDismissRequest = { editKey = null },
            title = { Text("Количество") },
            text = {
                OutlinedTextField(
                    value = editText, onValueChange = { editText = it }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.setQuantity(key, editText.replace(',', '.').toDoubleOrNull() ?: 0.0)
                    editKey = null
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { editKey = null }) { Text("Отмена") } }
        )
    }
}

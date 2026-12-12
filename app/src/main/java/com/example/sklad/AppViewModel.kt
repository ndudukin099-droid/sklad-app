package com.example.sklad

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import retrofit2.HttpException

enum class Screen { Login, Orders, Scan }

/** Picking: сборка по реализациям; Receiving: приёмка по заказам поставщикам. */
enum class Mode { Picking, Receiving }

class AppViewModel : ViewModel() {
    var screen by mutableStateOf(Screen.Login); private set
    var mode by mutableStateOf(Mode.Picking); private set
    var loading by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null)
    var orders by mutableStateOf<List<OrderShort>>(emptyList()); private set
    var order by mutableStateOf<OrderDetail?>(null); private set

    /** ключ "номенклатура|характеристика" -> отсканированное количество */
    val scanned = mutableStateMapOf<String, Double>()
    /** названия товаров, которых нет в документе */
    val extraNames = mutableStateMapOf<String, String>()

    private var api: SkladApi? = null
    private var lastCode = ""
    private var lastTime = 0L

    fun lineKey(l: OrderLine) = "${l.nomenclatureId}|${l.characteristicId}"

    private fun launchLoading(block: suspend () -> Unit) {
        viewModelScope.launch {
            loading = true
            try { block() } catch (e: Exception) { message = errorText(e) } finally { loading = false }
        }
    }

    private fun errorText(e: Exception): String = when {
        e is HttpException && e.code() == 401 -> "Неверный логин или пароль"
        e is HttpException && e.code() == 404 -> "Не найдено (404). Проверьте адрес и работу моста"
        e is HttpException -> "Ошибка сервера ${e.code()}"
        else -> "Нет связи с 1С: ${e.message ?: e.javaClass.simpleName}"
    }

    private suspend fun loadList(): List<OrderShort> = when (mode) {
        Mode.Picking -> api!!.sales()
        Mode.Receiving -> api!!.orders()
    }

    fun login(url: String, user: String, password: String) = launchLoading {
        api = ApiFactory.create(url, user, password)
        orders = loadList()
        screen = Screen.Orders
    }

    fun refreshOrders() = launchLoading { orders = loadList() }

    fun switchMode(m: Mode) {
        if (m == mode) return
        mode = m
        orders = emptyList()
        refreshOrders()
    }

    fun openOrder(id: String) = launchLoading {
        order = when (mode) {
            Mode.Picking -> api!!.sale(id)
            Mode.Receiving -> api!!.order(id)
        }
        scanned.clear(); extraNames.clear()
        screen = Screen.Scan
    }

    /** Возвращает true, если скан принят (не отфильтрован как дубль). */
    fun onScan(code: String): Boolean {
        val now = System.currentTimeMillis()
        if (code == lastCode && now - lastTime < 2000) return false
        lastCode = code; lastTime = now

        val o = order ?: return false
        val line = o.lines.firstOrNull { code in it.barcodes }
        if (line != null) {
            val k = lineKey(line)
            scanned[k] = (scanned[k] ?: 0.0) + 1
            message = null
            return true
        }
        // Нет в документе: спросим 1С, что это за товар
        viewModelScope.launch {
            try {
                val b = api!!.barcode(code)
                val k = "${b.nomenclatureId}|${b.characteristicId}"
                scanned[k] = (scanned[k] ?: 0.0) + 1
                if (o.lines.none { lineKey(it) == k }) extraNames[k] = b.name
                message = null
            } catch (e: HttpException) {
                message = if (e.code() == 404) "Штрихкод $code не найден в 1С" else errorText(e)
            } catch (e: Exception) {
                message = errorText(e)
            }
        }
        return true
    }

    fun decrement(key: String) {
        val v = (scanned[key] ?: 0.0) - 1
        if (v <= 0) { scanned.remove(key); extraNames.remove(key) } else scanned[key] = v
    }

    /** Ручной ввод количества (для товаров без штрихкода и больших количеств). */
    fun setQuantity(key: String, value: Double) {
        if (value <= 0) { scanned.remove(key); extraNames.remove(key) } else scanned[key] = value
    }

    /** Сколько позиций не совпало с документом (не добрано, лишнее, вне документа). */
    private fun differences(o: OrderDetail): Int {
        val keys = o.lines.map { lineKey(it) }.toSet()
        val inDoc = o.lines.count { (scanned[lineKey(it)] ?: 0.0) != it.quantity }
        val extra = scanned.keys.count { it !in keys && (scanned[it] ?: 0.0) > 0 }
        return inDoc + extra
    }

    fun send() {
        val o = order ?: return
        val lines = scanned.filter { it.value > 0 }.map {
            val (n, c) = it.key.split("|")
            ReceiptLine(n, c, it.value)
        }
        if (lines.isEmpty()) { message = "Ничего не отсканировано"; return }
        launchLoading {
            when (mode) {
                Mode.Picking -> {
                    val diff = differences(o)
                    api!!.sendPick(PickRequest(o.id, o.number, lines))
                    message = "Сборка по №${o.number} сохранена" +
                            if (diff > 0) " (расхождений: $diff)" else ""
                }
                Mode.Receiving -> {
                    val r = api!!.sendReceipt(ReceiptRequest(o.id, lines))
                    val outside = r.outsideOrder?.size ?: 0
                    message = "Создан документ №${r.number}" +
                            if (outside > 0) " (вне заказа: $outside поз., проверьте в 1С)" else ""
                }
            }
            scanned.clear(); extraNames.clear()
            orders = loadList()
            screen = Screen.Orders
        }
    }

    fun back() {
        when (screen) {
            Screen.Scan -> screen = Screen.Orders
            Screen.Orders -> { screen = Screen.Login; api = null }
            Screen.Login -> {}
        }
    }
}

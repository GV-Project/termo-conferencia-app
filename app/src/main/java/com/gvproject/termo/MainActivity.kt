package com.gvproject.termo

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val Navy = Color(0xFF0B1F3A)
val Gold = Color(0xFFB8954A)

fun num(s: String): Double? {
    val t = s.trim()
    return (if (t.contains(',')) t.replace(".", "").replace(',', '.') else t).toDoubleOrNull()
}

fun fmtN(d: Double) = if (d == Math.rint(d)) d.toLong().toString() else d.toString().replace('.', ',')

class VM(app: Application) : AndroidViewModel(app) {
    private val ctx: Context get() = getApplication()
    private val prefs = app.getSharedPreferences("cfg", Context.MODE_PRIVATE)
    var tela by mutableStateOf(0)
    var busy by mutableStateOf(false)
    var msg by mutableStateOf("")
    var cfg by mutableStateOf(loadCfg())
    var dataConf by mutableStateOf(SimpleDateFormat("dd/MM/yyyy", Locale("pt", "BR")).format(Date()))
    var arquivo by mutableStateOf("")
    val reqs = mutableStateListOf<ReqState>()
    var saidaUri: Uri? = null
    var saidaNome by mutableStateOf("")

    private fun loadCfg(): Cfg {
        val d = Cfg()
        return Cfg(
            prefs.getString("instituicao", d.instituicao)!!, prefs.getString("sigla", d.sigla)!!,
            prefs.getString("setor", d.setor)!!, prefs.getString("responsavel", d.responsavel)!!, prefs.getString("cargo", d.cargo)!!,
        )
    }

    fun salvarCfg(c: Cfg) {
        cfg = c
        prefs.edit().putString("instituicao", c.instituicao).putString("sigla", c.sigla).putString("setor", c.setor)
            .putString("responsavel", c.responsavel).putString("cargo", c.cargo).apply()
    }

    fun ler(uris: List<Uri>) {
        busy = true; msg = "Lendo comprovantes…"
        viewModelScope.launch {
            try {
                reqs.clear()
                for (u in uris) {
                    val scanBmp = withContext(Dispatchers.Default) { Scan.prep(Scan.load(ctx, u, 2000)) }
                    val f = File(ctx.cacheDir, "scan_${System.nanoTime()}.png")
                    withContext(Dispatchers.IO) { f.outputStream().use { scanBmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                    val o = Ocr.interpretar(Ocr.linhas(scanBmp))
                    val soma = o.itens.sumOf { it.pedido * it.preco }
                    val confere = o.totalOcr?.let { Math.abs(soma - it) < 0.01 }
                    val r = ReqState(f.path, o.totalOcr, confere, o.num, o.data, o.unidade)
                    o.itens.forEach { r.itens.add(ItemState(it.nome, fmtN(it.pedido), String.format(Locale("pt", "BR"), "%.2f", it.preco))) }
                    if (o.itens.isEmpty()) r.itens.add(ItemState())
                    reqs.add(r)
                }
                arquivo = nomeArquivo()
                tela = 1; msg = ""
            } catch (e: Exception) {
                msg = "Erro ao ler: ${e.message}"
            } finally { busy = false }
        }
    }

    fun addFotos(item: ItemState, uris: List<Uri>) {
        viewModelScope.launch {
            val novos = withContext(Dispatchers.Default) {
                uris.map { u ->
                    val b = Scan.load(ctx, u, 1000)
                    val f = File(ctx.cacheDir, "foto_${System.nanoTime()}.jpg")
                    f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                    f.path
                }
            }
            item.fotos.addAll(novos)
        }
    }

    private fun nomeArquivo(): String {
        val porAno = linkedMapOf<String, MutableList<String>>()
        for (r in reqs) {
            val p = r.num.split("/")
            if (p.size == 2) porAno.getOrPut(p[1]) { mutableListOf() }.add(p[0])
        }
        if (porAno.isEmpty()) return "Termo_Conferencia_Materiais"
        return "Termo_Conferencia_Materiais_Req_" + porAno.entries.joinToString("_") { (ano, l) ->
            (if (l.size == 2) l.joinToString("_e_") else l.joinToString("_")) + "-" + ano
        }
    }

    fun gerar() {
        busy = true; msg = "Gerando PDF…"
        viewModelScope.launch {
            try {
                val dados = reqs.map { r ->
                    PReq(r.num.trim(), r.data.trim(), r.unidade.trim(), r.itens.filter { it.nome.isNotBlank() }.map {
                        val p = num(it.pedido) ?: 0.0
                        PItem(it.nome.trim(), p, num(it.recebido) ?: p, num(it.preco) ?: 0.0, it.obs.trim(), it.fotos.toList())
                    }, r.scan)
                }
                val nome = arquivo.trim().ifBlank { "Termo_Conferencia_Materiais" }.replace(Regex("[^\\w.-]"), "_")
                val uri = withContext(Dispatchers.IO) {
                    val v = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, "$nome.pdf")
                        put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val u = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
                    ctx.contentResolver.openOutputStream(u)!!.use { PdfMaker(cfg, dataConf, dados).write(it) }
                    u
                }
                saidaUri = uri; saidaNome = "$nome.pdf"; tela = 2; msg = ""
            } catch (e: Exception) {
                msg = "Erro ao gerar: ${e.message}"
            } finally { busy = false }
        }
    }

    fun nova() { reqs.clear(); tela = 0; msg = "" }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Navy, secondary = Gold, background = Color(0xFFF3F5F8))) {
                Surface(Modifier.fillMaxSize(), color = Color(0xFFF3F5F8)) { App() }
            }
        }
    }
}

@Composable
fun Topo(titulo: String) {
    Column(Modifier.fillMaxWidth().background(Navy).padding(horizontal = 16.dp, vertical = 18.dp)) {
        Text("UERN · ALMOXARIFADO", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text(titulo, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
    Box(Modifier.fillMaxWidth().height(3.dp).background(Gold))
}

@Composable
fun Campo(v: String, onChange: (String) -> Unit, label: String, mod: Modifier = Modifier.fillMaxWidth(), num: Boolean = false) {
    OutlinedTextField(
        value = v, onValueChange = onChange, label = { Text(label) }, modifier = mod, singleLine = true,
        keyboardOptions = if (num) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
    )
}

@Composable
fun App(vm: VM = viewModel()) {
    Box(Modifier.fillMaxSize()) {
        when (vm.tela) { 0 -> Home(vm); 1 -> Revisao(vm); else -> Pronto(vm) }
        if (vm.busy) Column(Modifier.fillMaxSize().background(Color(0xAA000000)), verticalArrangement = Arrangement.Center, horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = Color.White); Spacer(Modifier.height(12.dp)); Text(vm.msg, color = Color.White)
        }
    }
}

@Composable
fun Home(vm: VM) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { if (it.isNotEmpty()) vm.ler(it) }
    var c by remember { mutableStateOf(vm.cfg) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Topo("Termo de Conferência de Materiais")
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("1. Anexe o comprovante de cada requisição", fontWeight = FontWeight.Bold)
            Campo(vm.dataConf, { vm.dataConf = it }, "Data da conferência")
            Text("Responsável", fontWeight = FontWeight.Bold)
            Campo(c.instituicao, { c = c.copy(instituicao = it) }, "Instituição")
            Campo(c.sigla, { c = c.copy(sigla = it) }, "Sigla")
            Campo(c.setor, { c = c.copy(setor = it) }, "Setor")
            Campo(c.responsavel, { c = c.copy(responsavel = it) }, "Nome do responsável")
            Campo(c.cargo, { c = c.copy(cargo = it) }, "Cargo")
            if (vm.msg.isNotBlank()) Text(vm.msg, color = Color(0xFFB3261E))
            Button({ vm.salvarCfg(c); pick.launch("image/*") }, Modifier.fillMaxWidth().height(54.dp)) { Text("Anexar comprovantes", fontSize = 16.sp) }
        }
    }
}

@Composable
fun Revisao(vm: VM) {
    var alvo by remember { mutableStateOf<ItemState?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { u -> alvo?.let { if (u.isNotEmpty()) vm.addFotos(it, u) } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Topo("2. Confira e anexe as fotos")
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            vm.reqs.forEach { r ->
                Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Requisição ${r.num.ifBlank { "?" }}", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        r.confere?.let {
                            if (it) Text("✔ A soma dos itens bate com o comprovante", color = Color(0xFF1E7B45), fontWeight = FontWeight.Bold)
                            else Text("⚠ A soma dos itens não bate com o total do comprovante: revise", color = Color(0xFFB35C00), fontWeight = FontWeight.Bold)
                        }
                        if (r.itens.size == 1 && r.itens[0].nome.isBlank()) Text("Não consegui ler os itens: digite abaixo.", color = Color(0xFFB35C00))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Campo(r.num, { r.num = it }, "Nº", Modifier.weight(1f))
                            Campo(r.data, { r.data = it }, "Atendida em", Modifier.weight(1f))
                        }
                        Campo(r.unidade, { r.unidade = it }, "Unidade requisitante")
                        r.itens.forEachIndexed { k, it ->
                            HorizontalDivider()
                            Campo(it.nome, { v -> it.nome = v }, "Item ${k + 1}")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Campo(it.pedido, { v -> it.pedido = v }, "Pedido", Modifier.weight(1f), true)
                                Campo(it.recebido, { v -> it.recebido = v }, "Recebido", Modifier.weight(1f), true)
                                Campo(it.preco, { v -> it.preco = v }, "Preço", Modifier.weight(1f), true)
                            }
                            Campo(it.obs, { v -> it.obs = v }, "Observação (opcional)")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton({ alvo = it; pick.launch("image/*") }, Modifier.weight(1f)) { Text("Fotos (${it.fotos.size})") }
                                TextButton({ r.itens.remove(it) }) { Text("Remover") }
                            }
                        }
                        OutlinedButton({ r.itens.add(ItemState()) }, Modifier.fillMaxWidth()) { Text("+ Adicionar item") }
                    }
                }
            }
            Campo(vm.arquivo, { vm.arquivo = it }, "Nome do arquivo")
            if (vm.msg.isNotBlank()) Text(vm.msg, color = Color(0xFFB3261E))
            Button({ vm.gerar() }, Modifier.fillMaxWidth().height(54.dp)) { Text("Gerar PDF", fontSize = 16.sp) }
            TextButton({ vm.nova() }, Modifier.fillMaxWidth()) { Text("Cancelar") }
        }
    }
}

@Composable
fun Pronto(vm: VM) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Topo("PDF gerado")
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("✔ ${vm.saidaNome}", color = Color(0xFF1E7B45), fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("Salvo na pasta Download do celular.")
            Button({
                val i = Intent(Intent.ACTION_VIEW).setDataAndType(vm.saidaUri, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                runCatching { ctx.startActivity(i) }
            }, Modifier.fillMaxWidth().height(54.dp)) { Text("Abrir PDF") }
            OutlinedButton({
                val i = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, vm.saidaUri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                ctx.startActivity(Intent.createChooser(i, "Compartilhar PDF"))
            }, Modifier.fillMaxWidth().height(54.dp)) { Text("Compartilhar") }
            TextButton({ vm.nova() }, Modifier.fillMaxWidth()) { Text("Nova conferência") }
        }
    }
}

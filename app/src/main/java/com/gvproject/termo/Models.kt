package com.gvproject.termo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class Cfg(
    val instituicao: String = "Universidade do Estado do Rio Grande do Norte",
    val sigla: String = "UERN",
    val setor: String = "Almoxarifado",
    val responsavel: String = "Vitor",
    val cargo: String = "Responsável pelo Almoxarifado",
)

data class ItemOcr(val nome: String, val pedido: Double, val preco: Double)
data class ReqOcr(
    val num: String, val data: String, val sigla: String, val unidade: String,
    val itens: List<ItemOcr>, val totalOcr: Double?,
)

class ItemState(nome: String = "", pedido: String = "", preco: String = "") {
    var nome by mutableStateOf(nome)
    var pedido by mutableStateOf(pedido)
    var recebido by mutableStateOf(pedido)
    var preco by mutableStateOf(preco)
    var obs by mutableStateOf("")
    val fotos = mutableStateListOf<String>()
}

class ReqState(val scan: String, val totalOcr: Double?, val confere: Boolean?, num: String, data: String, unidade: String) {
    var num by mutableStateOf(num)
    var data by mutableStateOf(data)
    var unidade by mutableStateOf(unidade)
    val itens = mutableStateListOf<ItemState>()
}

data class PItem(val nome: String, val pedido: Double, val recebido: Double, val preco: Double, val obs: String, val fotos: List<String>)
data class PReq(val num: String, val data: String, val unidade: String, val itens: List<PItem>, val scan: String)

package com.gvproject.termo

import java.text.Normalizer

/** Liga cada foto ao item certo pelas pistas de texto (marca, embalagem) lidas na imagem. */
object Casar {
    private fun sem(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    private val PISTAS = mapOf(
        "desinfet" to listOf("desinfet", "bombona"),
        "deterg" to listOf("tanlux", "deterg", "louca", "minuano", "uso domestico"),
        "pilha" to listOf("maxprint", "pilha", "alcalina", "lr6", "1,5v"),
        "sulfite" to listOf("allmax", "aleform", "sulfite", "resma", "a4 75", "75g"),
        "papel" to listOf("papeis especiais", "lograf", "off-set", "offset", "gramatura", "loja do grafico"),
        "cafe" to listOf("blend", "cafe", "tradicional", "a vacuo", "torrado"),
    )

    private fun categoria(nome: String): String? {
        val n = sem(nome)
        return when {
            "desinfet" in n -> "desinfet"
            "deterg" in n || "louca" in n -> "deterg"
            "pilha" in n -> "pilha"
            "sulfite" in n -> "sulfite"
            "papel" in n -> "papel"
            "cafe" in n -> "cafe"
            else -> null
        }
    }

    fun escolher(texto: String, itens: List<ItemState>): ItemState? {
        val t = sem(texto)
        var melhor: ItemState? = null
        var pts = 0
        for (item in itens) {
            val cat = categoria(item.nome) ?: continue
            val s = PISTAS.getValue(cat).count { it in t }
            if (s > pts) { pts = s; melhor = item }
        }
        return melhor
    }
}

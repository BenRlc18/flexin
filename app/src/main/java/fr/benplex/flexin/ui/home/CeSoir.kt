package fr.benplex.flexin.ui.home

import fr.benplex.flexin.Flexin
import fr.benplex.flexin.data.Item
import fr.benplex.flexin.ui.components.Section

internal const val CE_SOIR = "Ce soir on regarde…"

/**
 * Sélection « Ce soir on regarde… » de chaque rubrique : 20 titres tirés au hasard, renouvelés chaque jour à 9 h.
 * Le lendemain, aucun titre de la veille ; le surlendemain, 5 titres au plus de la sélection d'avant-hier peuvent revenir.
 * Jamais un titre regardé ces 120 derniers jours. Les trois dernières sélections sont gardées sur la TV, par compte.
 */
internal object CeSoir {
    private const val TAILLE = 20
    private const val RETOURS_MAX = 5
    private const val JOURS_VU = 120L

    fun selection(section: Section, liste: List<Item>): Rayon? {
        val prefs = Flexin.app.getSharedPreferences("flexin", android.content.Context.MODE_PRIVATE)
        val cle = "ceSoir.${Flexin.api.session.userId}.${section.name}"
        // Le « jour » change à 9 h (java.time n'existe qu'à partir d'Android 8 : les vieux sticks plantaient ici)
        val jour = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(System.currentTimeMillis() - 9 * 3_600_000L))
        fun lire(suffixe: String) = prefs.getString("$cle.$suffixe", "").orEmpty().split(',').filter { it.isNotEmpty() }

        val courants = if (prefs.getString("$cle.jour", null) == jour) lire("cur") else {
            val veille = lire("cur")
            val avantHier = lire("prev")
            val choix = tirer(liste, exclus = veille.toSet(), peuRevenir = avantHier.toSet())
            prefs.edit().putString("$cle.jour", jour).putString("$cle.cur", choix.joinToString(","))
                .putString("$cle.prev", veille.joinToString(",")).putString("$cle.prev2", avantHier.joinToString(",")).apply()
            choix
        }
        val parId = liste.associateBy { it.id }
        val items = courants.mapNotNull { parId[it] }
        return if (items.size >= 3) Rayon(CE_SOIR, items) else null
    }

    /** Version de l'accueil : des films de toute la bibliothèque. Les titres du jour sont gardés par identifiant et relus sur le serveur. */
    suspend fun accueil(): Rayon? {
        val prefs = Flexin.app.getSharedPreferences("flexin", android.content.Context.MODE_PRIVATE)
        val cle = "ceSoir.${Flexin.api.session.userId}.Accueil"
        val jour = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(System.currentTimeMillis() - 9 * 3_600_000L))
        fun lire(suffixe: String) = prefs.getString("$cle.$suffixe", "").orEmpty().split(',').filter { it.isNotEmpty() }
        val items = if (prefs.getString("$cle.jour", null) == jour) Flexin.api.parIds(lire("cur")) else {
            val veille = lire("cur"); val avantHier = lire("prev")
            val choix = tirer(Flexin.api.filmsAuHasard(200), exclus = veille.toSet(), peuRevenir = avantHier.toSet())
            prefs.edit().putString("$cle.jour", jour).putString("$cle.cur", choix.joinToString(","))
                .putString("$cle.prev", veille.joinToString(",")).apply()
            Flexin.api.parIds(choix)
        }
        return if (items.size >= 3) Rayon(CE_SOIR, items) else null
    }

    private fun tirer(liste: List<Item>, exclus: Set<String>, peuRevenir: Set<String>): List<String> {
        val limite = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
            .format(java.util.Date(System.currentTimeMillis() - JOURS_VU * 86_400_000L))
        val dispo = liste.filter { it.id !in exclus && (it.userData?.lastPlayed.orEmpty() < limite) }.shuffled()
        val neufs = dispo.filter { it.id !in peuRevenir }.take(TAILLE)
        val retours = if (neufs.size < TAILLE) dispo.filter { it.id in peuRevenir }.take(minOf(RETOURS_MAX, TAILLE - neufs.size)) else emptyList()
        return (neufs + retours).shuffled().map { it.id }
    }
}

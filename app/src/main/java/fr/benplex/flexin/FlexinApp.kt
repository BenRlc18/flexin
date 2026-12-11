package fr.benplex.flexin

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache

/**
 * Application : règle le chargeur d'images une fois pour toutes.
 * - Cache disque (150 Mo au plus, moins sur une TV presque pleine) qui ignore les en-têtes du serveur : une affiche déjà vue revient tout de suite
 *   (Jellyfin renvoie souvent « no-cache » sur les images, elles étaient retéléchargées à chaque passage).
 * - Cache mémoire limité à 20 % de la mémoire de l'appli : assez pour revenir sur une rangée sans recharger,
 *   sans étouffer les petits appareils (Fire Stick).
 * - Fondu court (180 ms) à l'arrivée des affiches et vignettes.
 * - Petite mémoire (Fire Stick…) : cache réduit à 15 % et images en 16 bits.
 * (Coil vide lui-même son cache mémoire quand le système manque de mémoire.)
 */
class FlexinApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        fr.benplex.flexin.data.Plantages.installer(this)
        // APK de la dernière mise à jour : installé (l'appli vient de redémarrer dessus), il ne sert plus. 4 à 9 Mo
        // restaient sinon dans le cache jusqu'à la mise à jour suivante.
        Thread { cacheDir.resolve("updates").deleteRecursively() }.start()
    }

    /**
     * Cache des affiches et des fonds : 5 % de la place libre, entre 60 et 150 Mo. 150 Mo gardent des milliers
     * d'affiches ; avant, 300 Mo fixes, beaucoup pour un stick de 8 Go souvent presque plein.
     */
    private fun tailleCache(): Long = runCatching {
        val libre = android.os.StatFs(cacheDir.path).availableBytes
        (libre / 20).coerceIn(60L * 1024 * 1024, 150L * 1024 * 1024)
    }.getOrDefault(100L * 1024 * 1024)

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(if (fr.benplex.flexin.data.TvCaps.petiteMemoire(this)) 0.15 else 0.20).build() }
        // Petite mémoire : images en 16 bits (deux fois moins lourdes, la différence ne se voit pas sous les voiles)
        .allowRgb565(fr.benplex.flexin.data.TvCaps.petiteMemoire(this))
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes(tailleCache()).build() }
        .respectCacheHeaders(false)
        .crossfade(180)
        .build()
}

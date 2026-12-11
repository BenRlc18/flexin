package fr.benplex.flexin.ui.home

import androidx.test.core.app.ApplicationProvider
import fr.benplex.flexin.Flexin
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Garde-fou : créer l'écran d'accueil ne doit pas planter (un ordre d'initialisation fautif l'a déjà fait en 0.20.1). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeVmTest {
    @Test fun creationSansPlantage() {
        Flexin.init(ApplicationProvider.getApplicationContext())
        HomeVm()
        SectionVm()
    }
}

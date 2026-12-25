package `in`.ac.soet.connect.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class AppDestinationTest {

    @Test
    fun destinationsHaveUniqueRoutes() {
        val routes = AppDestination.entries.map { it.route }
        assertEquals(routes.size, routes.toSet().size)
    }

    @Test
    fun websiteIsTheStartDestination() {
        assertEquals(AppDestination.Website, AppDestination.entries.first())
    }
}

package cl.erz.sailer.site

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackersTest {

    @Test fun trackersAreBlocked() {
        listOf(
            "https://www.googletagmanager.com/gtag/js?id=G-1",
            "https://www.google-analytics.com/g/collect?v=2&dl=https%3A%2F%2Fwww.u-cursos.cl%2F&x={y}|z",
            "https://region1.analytics.google.com/g/collect",
            "https://stats.g.doubleclick.net/g/collect",
            "https://fonts.googleapis.com/css2?family=Open+Sans:wght@400|Lato",
            "https://fonts.gstatic.com/s/a.woff2",
            "https://proxy.ucampus.cl:51102/socket.io/?EIO=4&transport=polling",
        ).forEach { assertTrue(it, Trackers.isBlocked(it)) }
    }

    @Test fun theSiteIsNot() {
        listOf(
            "https://www.u-cursos.cl/d/js/jquery.javascript_v34773.js",
            "https://static.u-cursos.cl/images/cargos/alumno.svg",
            "https://ucampus.uchile.cl/d/r/usuario/a.jpg",
            "https://proxy.ucampus.cl/x",
            "https://challenges.cloudflare.com/turnstile/v0/api.js",
            "https://www.google.com/jsapi",
            "https://notgoogle-analytics.com/",
            "https://www.u-cursos.cl/?u=https://www.google-analytics.com/",
            "about:blank", "data:text/html,x", "",
        ).forEach { assertFalse(it, Trackers.isBlocked(it)) }
    }
}

package cl.erz.sailer.site

import android.content.Context
import cl.erz.sailer.page.Block
import cl.erz.sailer.page.PageParser
import cl.erz.sailer.page.SiteClient
import cl.erz.sailer.page.SitePage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * The icon of what the user is in each of their groups. The side menu has it
 * for courses, but not for groups: it's in the group's Integrantes. Opening
 * that page counts as a visit in the group's statistics, so it's asked for
 * once and kept. Only used from the main thread.
 */
object GroupRoles {

    private const val PREFS = "group_roles"
    private val MEMBERS = Regex("^(https://(?:www\\.)?u-cursos\\.cl/[^?#]+/grupos/\\d+/\\d+/)integrantes/?(?:[?#].*)?$")

    // Not the screen's: closing it halfway would mean asking again.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val asked = mutableMapOf<String, Deferred<String?>>()

    /** The icon of [user]'s role in [group], null if it can't be known. Both are the menu's addresses. */
    suspend fun icon(context: Context, user: String, group: String): String? {
        val app = context.applicationContext
        val key = key(user, group) ?: return null
        prefs(app).getString(key, null)?.let { return it }
        return asked.getOrPut(key) {
            scope.async {
                try {
                    val loaded = SiteClient(app).page(group.trimEnd('/') + "/integrantes/")
                    val page = withContext(Dispatchers.Default) { PageParser.parse(loaded.html, loaded.url) }
                    // Whoever isn't in the list isn't looked for again until the app restarts.
                    iconIn(page, user)?.also { prefs(app).edit().putString(key, it).apply() }
                } catch (e: IOException) {
                    asked.remove(key)
                    null
                } catch (e: PageParser.LoggedOutException) {
                    asked.remove(key)
                    null
                }
            }
        }.await()
    }

    /** Takes the role from [page] if it's a group's members: it may have changed. */
    fun learn(context: Context, page: SitePage) {
        val group = MEMBERS.find(page.url)?.groupValues?.get(1) ?: return
        val user = SiteMenu.readCache(context)?.let(SiteMenu::parse)?.user?.href ?: return
        val key = key(user, group) ?: return
        iconIn(page, user)?.let { prefs(context).edit().putString(key, it).apply() }
    }

    fun clear(context: Context) {
        asked.values.forEach { it.cancel() }
        asked.clear()
        prefs(context).edit().clear().apply()
    }

    internal fun iconIn(page: SitePage, user: String): String? {
        val id = SiteMenu.personId(user) ?: return null
        return page.blocks.filterIsInstance<Block.Item>()
            .firstOrNull { item -> listOfNotNull(item.url, item.person?.url).any { SiteMenu.personId(it) == id } }?.person?.role?.icon
    }

    private fun key(user: String, group: String) = SiteMenu.personId(user)?.let { "$it ${group.trimEnd('/')}" }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

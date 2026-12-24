package cl.erz.sailer.ui.page

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.view.MenuProvider
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import cl.erz.sailer.R
import cl.erz.sailer.databinding.FragmentPageBinding
import cl.erz.sailer.page.Block
import cl.erz.sailer.page.Link
import cl.erz.sailer.page.PageParser
import cl.erz.sailer.page.SiteClient
import cl.erz.sailer.page.SitePage
import cl.erz.sailer.page.SiteRoutes
import cl.erz.sailer.page.Star
import cl.erz.sailer.page.Switch
import cl.erz.sailer.ui.CalendarActivity
import cl.erz.sailer.ui.theme.Palette
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.Normalizer

/**
 * One of the site's pages, native: fetched with the app's session, read by
 * PageParser and listed by PageAdapter. MainActivity shows a course's sections
 * with it, PageActivity whatever is opened from them.
 */
class PageFragment : Fragment(), PageAdapter.Listener, MenuProvider {

    interface Host {
        fun onPageShown(page: SitePage)
        /** The session ended: log in again and come back to [url]. */
        fun onSessionExpired(url: String)
        /** [url] turned out to have no native version, or to be another screen's. */
        fun onNotNative(url: String)
    }

    private var binding: FragmentPageBinding? = null
    private lateinit var adapter: PageAdapter
    private val client by lazy { SiteClient(requireContext().applicationContext) }
    private val host get() = requireActivity() as Host
    private val activity get() = requireActivity() as AppCompatActivity

    private var url: String? = null
    private var post: List<Pair<String, String>>? = null
    var page: SitePage? = null
        private set
    private var blocks: List<Block> = emptyList()
    private var next: String? = null
    private var posterPage = 0
    private var loadJob: Job? = null
    private var moreJob: Job? = null
    private var filter = ""

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentPageBinding.inflate(inflater, container, false).also { binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = binding ?: return
        val palette = Palette.of(requireContext())
        adapter = PageAdapter(viewLifecycleOwner.lifecycleScope, palette, this)
        binding.list.layoutManager = LinearLayoutManager(requireContext())
        binding.list.adapter = adapter
        binding.list.addItemDecoration(DividerItemDecoration(requireContext(), DividerItemDecoration.VERTICAL))
        binding.list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val manager = recyclerView.layoutManager as LinearLayoutManager
                if (manager.findLastVisibleItemPosition() >= adapter.itemCount - 4) loadMore()
                if (dy > 0) binding.action.shrink() else if (dy < 0) binding.action.extend()
            }
        })
        binding.swipe.setColorSchemeColors(palette.accent)
        binding.swipe.setProgressBackgroundColorSchemeColor(palette.surface)
        binding.swipe.setOnRefreshListener { reload() }
        binding.errorRetry.setOnClickListener { reload() }
        binding.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                val target = tab.tag as? String ?: return
                if (SiteRoutes.isNative(target) && !CalendarActivity.isCalendarUrl(target)) load(target) else onUrl(target)
            }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        requireActivity().addMenuProvider(this, viewLifecycleOwner, Lifecycle.State.STARTED)
        url?.let { load(it, post) }
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }

    /** Shows [url]; [post] is for pages the site only opens with a form's data. */
    fun load(url: String, post: List<Pair<String, String>>? = null) {
        val isSame = url == this.url
        this.url = url
        this.post = post
        val binding = binding ?: return
        loadJob?.cancel()
        moreJob?.cancel()
        moreJob = null
        binding.errorBox.visibility = View.GONE
        binding.swipe.isRefreshing = true
        if (!isSame) {
            filter = ""
            binding.action.visibility = View.GONE
            adapter.submit(emptyList(), isLoadingMore = false, clampPosts = true)
        }
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val loaded = client.page(url, post)
                val finalUrl = loaded.url
                if (CalendarActivity.isCalendarUrl(finalUrl) || !SiteRoutes.isNative(finalUrl)) {
                    host.onNotNative(finalUrl)
                    return@launch
                }
                val parsed = withContext(Dispatchers.Default) { PageParser.parse(loaded.html, finalUrl) }
                if (parsed.blocks.any { it is Block.Form } || (parsed.blocks.isEmpty() && parsed.actions.isEmpty())) {
                    host.onNotNative(finalUrl)
                    return@launch
                }
                show(parsed, keepPosition = isSame)
            } catch (e: SiteClient.ExternalRedirectException) {
                SiteNavigator.openOutside(activity, e.url)
            } catch (e: SiteClient.NotLoggedInException) {
                host.onSessionExpired(url)
            } catch (e: PageParser.LoggedOutException) {
                host.onSessionExpired(url)
            } catch (e: IOException) {
                if (adapter.itemCount > 0) SiteNavigator.say(activity, getString(R.string.page_error_network))
                else {
                    binding.errorText.setText(R.string.page_error_network)
                    binding.errorBox.visibility = View.VISIBLE
                }
            } finally {
                binding.swipe.isRefreshing = false
            }
        }
    }

    fun reload() {
        url?.let { load(it, post) }
    }

    private fun show(page: SitePage, keepPosition: Boolean) {
        val binding = binding ?: return
        this.page = page
        blocks = page.blocks
        next = page.next
        posterPage = 0
        adapter.forgetChanges()
        submit()
        if (!keepPosition) {
            // A link to one message of a conversation starts there.
            val target = OPEN_MESSAGE.find(page.url)?.groupValues?.get(1)
            val at = blocks.indexOfFirst { it is Block.Post && it.id == target }
            (binding.list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(at.coerceAtLeast(0), 0)
        }

        binding.tabs.visibility = if (page.tabs.size > 1) View.VISIBLE else View.GONE
        binding.tabs.removeAllTabs()
        // Tagged after being added: only taps should load something.
        for (tab in page.tabs) binding.tabs.addTab(binding.tabs.newTab().setText(tab.label), tab.isSelected)
        page.tabs.forEachIndexed { i, tab -> binding.tabs.getTabAt(i)?.tag = tab.url }

        val main = page.actions.firstOrNull { !it.needsConfirmation }
        binding.action.visibility = if (main == null) View.GONE else View.VISIBLE
        if (main != null) {
            binding.action.text = main.label
            binding.action.setIconResource(if (SiteRoutes.isDownload(main.url)) R.drawable.ic_download else if (SiteRoutes.isSite(main.url)) R.drawable.ic_add else R.drawable.ic_chevron_right)
            binding.action.extend()
            binding.action.setOnClickListener { onLink(main) }
        }
        host.onPageShown(page)
        requireActivity().invalidateOptionsMenu()
        markRead(page)
    }

    private fun submit() {
        val shown = if (filter.isEmpty()) blocks else filtered(filter)
        adapter.submit(shown, isLoadingMore = filter.isEmpty() && hasMore(), clampPosts = page?.module != POSTERS)
    }

    // What the site does when a conversation with news is opened.
    private fun markRead(page: SitePage) {
        val root = page.blocks.firstOrNull() as? Block.Post ?: return
        if (!root.isUnread || OPEN_MESSAGE.find(page.url) == null) return
        viewLifecycleOwner.lifecycleScope.launch {
            runCatching { client.call(page.url.substringBefore('?') + "leido?id_mensaje=${root.id}") }
        }
    }

    // --- Long lists ---

    private fun hasMore() = next != null || (page?.module == POSTERS && posterPage >= 0 && blocks.isNotEmpty() && page?.url?.contains("detalle") == false)

    private fun loadMore() {
        val page = page ?: return
        if (moreJob?.isActive == true || loadJob?.isActive == true || !hasMore() || filter.isNotEmpty()) return
        moreJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val target = next
                val more = if (target != null) {
                    val loaded = client.page(target)
                    val parsed = withContext(Dispatchers.Default) { PageParser.parse(loaded.html, loaded.url) }
                    next = parsed.next?.takeIf { it != target }
                    parsed.blocks.filterNot { it is Block.Search || it is Block.Filter || it is Block.Empty }
                } else {
                    val json = client.call(page.url.substringBefore('?') + "?p=${posterPage + 1}")
                    val posters = runCatching { PageParser.posters(json, page.url) }.getOrDefault(emptyList())
                    posterPage = if (posters.isEmpty()) -1 else posterPage + 1
                    posters
                }
                // The next page repeats the heading the last one ended in.
                val lastHeading = blocks.lastOrNull { it is Block.Heading }
                val fresh = (if (more.firstOrNull() == lastHeading) more.drop(1) else more).filterNot { it is Block.Item && it in blocks }
                blocks = blocks + fresh
                adapter.append(fresh, hasMore())
            } catch (e: IOException) {
                next = null
                posterPage = -1
                adapter.append(emptyList(), false)
                SiteNavigator.say(activity, getString(R.string.page_error_network))
            } catch (e: PageParser.LoggedOutException) {
                host.onSessionExpired(page.url)
            }
        }
    }

    /** The rows that contain every word of [query], under their headings. */
    private fun filtered(query: String): List<Block> {
        val words = plain(query).split(' ').filter { it.isNotEmpty() }
        val result = mutableListOf<Block>()
        var heading: Block.Heading? = null
        for (block in blocks) {
            val text = when (block) {
                is Block.Heading -> { heading = block; continue }
                is Block.Item -> listOf(block.title, block.subtitle, block.person?.name, block.date) + block.pills.map { it.text } + block.cells.map { it.text }
                is Block.Post -> listOf(block.title, block.person?.name, block.html)
                is Block.Switches -> listOf(block.label)
                is Block.Field -> listOf(block.label, block.html)
                else -> continue
            }
            val haystack = plain((text + heading?.text).filterNotNull().joinToString(" "))
            if (words.all { it in haystack }) {
                heading?.let { if (it !in result) result += it }
                result += block
            }
        }
        return result.ifEmpty { listOf(Block.Empty(getString(R.string.page_filter_empty))) }
    }

    private fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

    // --- PageAdapter.Listener ---

    override fun onUrl(url: String) = SiteNavigator.open(activity, url)
    override fun onLink(link: Link) = SiteNavigator.open(activity, link)
    override fun onDownload(url: String) = SiteNavigator.download(activity, url)
    override fun onImage(url: String) = startActivity(ImageActivity.intent(requireContext(), url))
    override fun onReload(url: String) = load(url)
    override fun onReply(post: Block.Post) {
        page?.let { SiteNavigator.openWeb(activity, it.url) }
    }

    override fun onStar(star: Star, result: (Star?) -> Unit) {
        viewLifecycleOwner.lifecycleScope.launch {
            // The site answers with the star's new link.
            val changed = runCatching { PageParser.star(client.call(star.url), page?.url.orEmpty()) }.getOrNull()
            if (changed == null) SiteNavigator.say(activity, getString(R.string.page_save_failed))
            result(changed)
        }
    }

    override fun onSwitch(switch: Switch, result: (Boolean) -> Unit) {
        viewLifecycleOwner.lifecycleScope.launch {
            val saved = runCatching { client.call(switch.url, post = true).isNotBlank() }.getOrDefault(false)
            if (!saved) SiteNavigator.say(activity, getString(R.string.page_save_failed))
            result(saved)
        }
    }

    // --- Menu ---

    override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
        val page = page ?: return
        if (isHidden) return
        if (page.blocks.count { it is Block.Item || it is Block.Switches } >= MIN_ROWS_TO_FILTER) {
            val item = menu.add(Menu.NONE, MENU_FILTER, 0, R.string.page_filter).setIcon(R.drawable.ic_search)
            item.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM or MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW)
            item.actionView = SearchView(activity.supportActionBar?.themedContext ?: requireContext()).apply {
                queryHint = getString(R.string.page_filter)
                maxWidth = Int.MAX_VALUE
                setOnQueryTextListener(object : SearchView.OnQueryTextListener {
                    override fun onQueryTextSubmit(query: String) = true
                    override fun onQueryTextChange(text: String): Boolean {
                        if (text.trim() != filter) {
                            filter = text.trim()
                            submit()
                        }
                        return true
                    }
                })
            }
        }
        val main = page.actions.firstOrNull { !it.needsConfirmation }
        page.actions.filter { it !== main }.forEachIndexed { i, link -> menu.add(Menu.NONE, MENU_ACTIONS + i, 1, link.label) }
        page.place.actions.forEachIndexed { i, action -> menu.add(Menu.NONE, MENU_PLACE + i, 2, action.label) }
        menu.add(Menu.NONE, MENU_SHARE, 3, R.string.share_chooser_title)
        menu.add(Menu.NONE, MENU_WEB, 4, R.string.calendar_open_web)
    }

    override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
        val page = page ?: return false
        if (isHidden) return false
        val main = page.actions.firstOrNull { !it.needsConfirmation }
        when (val id = menuItem.itemId) {
            MENU_SHARE -> startActivity(Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, page.url), getString(R.string.share_chooser_title)))
            MENU_WEB -> SiteNavigator.openWeb(activity, page.url)
            in MENU_ACTIONS until MENU_PLACE -> page.actions.filter { it !== main }.getOrNull(id - MENU_ACTIONS)?.let(::onLink)
            in MENU_PLACE until MENU_PLACE + 100 -> page.place.actions.getOrNull(id - MENU_PLACE)?.let { load(it.url) }
            else -> return false
        }
        return true
    }

    private companion object {
        const val POSTERS = "afiches"
        const val MIN_ROWS_TO_FILTER = 12
        const val MENU_FILTER = 2001
        const val MENU_SHARE = 2002
        const val MENU_WEB = 2003
        const val MENU_ACTIONS = 2100
        const val MENU_PLACE = 2200
        val OPEN_MESSAGE = Regex("[?&]id_mensaje=(\\d+)")
    }
}

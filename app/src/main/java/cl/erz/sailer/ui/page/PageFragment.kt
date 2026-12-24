package cl.erz.sailer.ui.page

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.text.HtmlCompat
import androidx.core.view.MenuProvider
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import cl.erz.sailer.R
import cl.erz.sailer.databinding.FragmentPageBinding
import cl.erz.sailer.page.Archive
import cl.erz.sailer.page.Block
import cl.erz.sailer.page.FormState
import cl.erz.sailer.page.Grades
import cl.erz.sailer.page.Link
import cl.erz.sailer.page.PageParser
import cl.erz.sailer.page.SiteChanges
import cl.erz.sailer.page.SiteClient
import cl.erz.sailer.page.SiteForm
import cl.erz.sailer.page.SitePage
import cl.erz.sailer.page.SiteRoutes
import cl.erz.sailer.page.Star
import cl.erz.sailer.page.Switch
import cl.erz.sailer.page.News
import cl.erz.sailer.page.Person
import cl.erz.sailer.page.Tone
import cl.erz.sailer.site.GroupRoles
import cl.erz.sailer.ui.CalendarActivity
import cl.erz.sailer.ui.theme.Palette
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.elevation.ElevationOverlayProvider
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.text.Normalizer

/**
 * One of the site's pages, native: fetched with the app's session, read by
 * PageParser and listed by PageAdapter. HomeActivity shows a course's sections
 * with it, PageActivity whatever is opened from them.
 */
class PageFragment : Fragment(), PageAdapter.Listener, MenuProvider {

    interface Host {
        fun onPageShown(page: SitePage)
        /** The session ended: log in again and come back to [url]. */
        fun onSessionExpired(url: String)
        /** [url] turned out to have no native version, or to be another screen's. */
        fun onNotNative(url: String)
        /** A form was sent; the site went on to [url]. */
        fun onSaved(url: String)
    }

    private var binding: FragmentPageBinding? = null
    private lateinit var adapter: PageAdapter
    private lateinit var divider: DividerItemDecoration
    private lateinit var threadLines: ThreadLines
    private val client by lazy { SiteClient(requireContext().applicationContext) }
    private val host get() = requireActivity() as Host
    private val activity get() = requireActivity() as AppCompatActivity

    private var url: String? = null
    private var post: List<Pair<String, String>>? = null
    var page: SitePage? = null
        private set
    private var blocks: List<Block> = emptyList()
    private var next: String? = null
    private var pagesLoaded = 1
    // The place to go back to once its page loads, after this screen was closed by Android.
    private var restored: Pair<String, Spot>? = null
    private var posterPage = 0
    private var loadJob: Job? = null
    private var moreJob: Job? = null
    private var peopleJob: Job? = null
    private var filter = ""
    private var formView: FormView? = null
    private var changesSeen = SiteChanges.count

    private fun askToDiscard(onDiscard: () -> Unit) {
        MaterialAlertDialogBuilder(requireContext())
            .setMessage(R.string.form_discard)
            .setPositiveButton(R.string.form_discard_yes) { _, _ -> onDiscard() }
            .setNegativeButton(R.string.form_keep, null)
            .setOnDismissListener { page?.let(::showTabs) } // Back to the tab still on screen.
            .show()
    }

    private var onFilesPicked: ((List<Uri>) -> Unit)? = null
    private val filePicker = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) onFilesPicked?.invoke(uris)
        onFilesPicked = null
    }

    // Leaving a form asks first if there's something written in it.
    private val leaveForm = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            fun leave() {
                isEnabled = false
                requireActivity().onBackPressedDispatcher.onBackPressed()
            }
            if (formView?.isChanged == true) askToDiscard(::leave) else leave()
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentPageBinding.inflate(inflater, container, false).also { binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = binding ?: return
        val palette = Palette.of(requireContext())
        adapter = PageAdapter(viewLifecycleOwner.lifecycleScope, palette, this)
        binding.list.layoutManager = LinearLayoutManager(requireContext())
        binding.list.adapter = adapter
        divider = DividerItemDecoration(requireContext(), DividerItemDecoration.VERTICAL)
        binding.list.addItemDecoration(divider)
        threadLines = ThreadLines(palette, adapter)
        binding.list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val manager = recyclerView.layoutManager as LinearLayoutManager
                if (manager.findLastVisibleItemPosition() >= adapter.itemCount - 4) loadMore()
                if (dy > 0) binding.action.shrink() else if (dy < 0) binding.action.extend()
            }
        })
        binding.swipe.setColorSchemeColors(palette.accentText)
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
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, leaveForm)
        requireActivity().addMenuProvider(this, viewLifecycleOwner, Lifecycle.State.STARTED)
        url?.let { load(it, post) }
    }

    override fun onResume() {
        super.onResume()
        if (binding != null) adapter.showOpenings()
        // Something was saved in a screen opened from this one.
        if (changesSeen != SiteChanges.count && formView == null && page != null && !isHidden) reload()
        changesSeen = SiteChanges.count
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }

    /** Shows [url]; [post] is for pages the site only opens with a form's data. */
    fun load(url: String, post: List<Pair<String, String>>? = null) {
        if (binding != null && formView?.isChanged == true) {
            return askToDiscard {
                formView = null
                load(url, post)
            }
        }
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
                val forms = parsed.blocks.filterIsInstance<Block.Form>()
                if (forms.size > 1 || forms.any { !canFill(it.form) } || (forms.isNotEmpty() && parsed.module in ANSWERED) || (parsed.blocks.isEmpty() && parsed.actions.isEmpty())) {
                    host.onNotNative(finalUrl)
                    return@launch
                }
                val old = if (isSame) spot() else null
                val target = old ?: restored?.takeIf { it.first == url }?.second
                pagesLoaded = 1
                val complete = withNews(onlyGrade(url, parsed)).let { if (target != null) upTo(target, it) else it }
                // Where it is by now, if it went on being read while loading.
                val spot = (if (isSame) spot() else null)?.takeIf { now -> complete.blocks.any { key(it) == now.key } } ?: target
                restored = null
                show(complete, keepPosition = isSame)
                spot?.let(::goTo)
                binding.swipe.isRefreshing = false
                showContents(complete)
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

    /** Adds what's inside a compressed file to its page. */
    private suspend fun showContents(page: SitePage) {
        val address = page.contents ?: return
        val files = try {
            val loaded = client.page(address)
            withContext(Dispatchers.Default) { Archive.parse(loaded.html, loaded.url) }
        } catch (e: IOException) {
            null
        }
        if (binding == null || this.page !== page) return
        blocks = blocks + when {
            files == null -> listOf(Block.Text(getString(R.string.archive_failed)))
            files.isEmpty() -> return
            else -> listOf(Block.Heading(resources.getQuantityString(R.plurals.archive_contents, files.size, files.size))) + files
        }
        submit()
    }

    /** If [url] is about one of the grades in [page]: that one, and how the class did. */
    private suspend fun onlyGrade(url: String, page: SitePage): SitePage {
        val item = Grades.find(url, page) ?: return page
        val info = item.grade ?: return page
        val statistics = try {
            val loaded = client.page(info.statistics)
            withContext(Dispatchers.Default) { PageParser.parse(loaded.html, loaded.url) }.blocks
        } catch (e: SiteClient.NotLoggedInException) {
            throw e
        } catch (e: IOException) {
            listOf(Block.Text(getString(R.string.page_error_network)))
        }
        return page.copy(tabs = emptyList(), blocks = Grades.page(item, statistics, getString(R.string.page_statistics), getString(R.string.page_detail)))
    }

    /** An institution's front page with its news in full, if they come in time. */
    private suspend fun withNews(page: SitePage): SitePage {
        val section = News.section(page) ?: return page
        val scope = viewLifecycleOwner.lifecycleScope
        var blocks = page.blocks
        withTimeoutOrNull(NEWS_TIMEOUT_MS) {
            var target: String? = section
            repeat(NEWS_PAGES) {
                val from = target?.takeIf { News.isIncomplete(blocks) } ?: return@repeat
                // Apart, so that waiting for it can be given up.
                val news = scope.async(Dispatchers.Default) {
                    runCatching { client.page(from).let { PageParser.parse(it.html, it.url) } }.getOrNull()
                }.await()
                blocks = News.complete(blocks, news?.blocks.orEmpty())
                target = news?.next
            }
        }
        return page.copy(blocks = blocks + Block.Text("<a href=\"$section\">${getString(R.string.page_all_news)}</a>"))
    }

    fun reload() {
        url?.let { load(it, post) }
    }

    private fun show(page: SitePage, keepPosition: Boolean) {
        val binding = binding ?: return
        this.page = page
        // What was opened stays so when the page is loaded again.
        val folds = if (keepPosition) blocks.filterIsInstance<Block.Fold>().associateBy { it.url } else emptyMap()
        blocks = page.blocks.map { block ->
            val old = (block as? Block.Fold)?.let { folds[it.url] } ?: return@map block
            block.copy(rows = block.rows ?: old.rows, isOpen = old.isOpen && (block.rows ?: old.rows) != null)
        }
        next = page.next
        posterPage = 0
        adapter.forgetChanges()
        formView = null
        // Cards, not rows.
        binding.list.removeItemDecoration(divider)
        binding.list.removeItemDecoration(threadLines)
        if (page.blocks.any { it is Block.Post && it.depth > 0 }) binding.list.addItemDecoration(threadLines)
        else if (page.blocks.none { it is Block.Profile || it is Block.Form }) binding.list.addItemDecoration(divider)
        val hasForm = page.blocks.any { it is Block.Form }
        leaveForm.isEnabled = hasForm
        // Pulling down would lose what was typed.
        binding.swipe.isEnabled = !hasForm
        submit()
        if (!keepPosition) {
            // A link to one message of a conversation starts there.
            val target = OPEN_MESSAGE.find(page.url)?.groupValues?.get(1)
            val at = blocks.indexOfFirst { it is Block.Post && it.id == target }
            (binding.list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(at.coerceAtLeast(0), 0)
        }

        showTabs(page)

        val main = page.actions.firstOrNull { !it.needsConfirmation }
        binding.action.visibility = if (main == null || hasForm) View.GONE else View.VISIBLE
        if (main != null) {
            binding.action.text = main.label
            binding.action.setIconResource(if (SiteRoutes.isDownload(main.url)) R.drawable.ic_download else if (SiteRoutes.isSite(main.url)) R.drawable.ic_add else R.drawable.ic_chevron_right)
            binding.action.extend()
            binding.action.setOnClickListener { onLink(main) }
        }
        host.onPageShown(page)
        GroupRoles.learn(requireContext(), page)
        requireActivity().invalidateOptionsMenu()
        markRead(page)
    }

    private fun showTabs(page: SitePage) {
        val tabs = binding?.tabs ?: return
        tabs.visibility = if (page.tabs.size > 1) View.VISIBLE else View.GONE
        tabs.removeAllTabs()
        // Tagged after being added: only taps should load something.
        for (tab in page.tabs) tabs.addTab(tabs.newTab().setText(tab.label), tab.isSelected)
        page.tabs.forEachIndexed { i, tab -> tabs.getTabAt(i)?.tag = tab.url }
    }

    private fun submit() {
        adapter.submit(shown(), isLoadingMore = filter.isEmpty() && hasMore(), clampPosts = page?.module != POSTERS)
    }

    private fun shown(): List<Block> =
        (if (filter.isEmpty()) blocks else filtered(filter)).flatMap { if (it is Block.Fold && it.isOpen) listOf(it) + it.rows.orEmpty() else listOf(it) }

    override fun onFold(fold: Block.Fold) {
        if (fold.isLoading) return
        if (fold.rows != null) return change(fold.url) { it.copy(isOpen = !it.isOpen) }
        change(fold.url) { it.copy(isLoading = true) }
        viewLifecycleOwner.lifecycleScope.launch {
            var rows: List<Block>? = null
            try {
                val loaded = client.page(fold.url)
                val parsed = withContext(Dispatchers.Default) { PageParser.parse(loaded.html, loaded.url) }
                rows = parsed.blocks.firstOrNull { it is Block.Fold && it.url == fold.url }?.let { (it as Block.Fold).rows }.orEmpty()
            } catch (e: SiteClient.NotLoggedInException) {
                url?.let(host::onSessionExpired)
            } catch (e: PageParser.LoggedOutException) {
                url?.let(host::onSessionExpired)
            } catch (e: IOException) {
                SiteNavigator.say(activity, getString(R.string.page_error_network))
            }
            change(fold.url) { it.copy(rows = rows, isOpen = rows != null, isLoading = false) }
        }
    }

    private fun change(fold: String, with: (Block.Fold) -> Block.Fold) {
        blocks = blocks.map { if (it is Block.Fold && it.url == fold) with(it) else it }
        if (binding != null) adapter.update(shown())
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

    /** What the page at [target] adds to [before], and the address of the one after it. */
    private suspend fun nextPage(target: String, before: List<Block>): Pair<List<Block>, String?> {
        val loaded = client.page(target)
        val parsed = withContext(Dispatchers.Default) { PageParser.parse(loaded.html, loaded.url) }
        val more = parsed.blocks.filterNot { it is Block.Search || it is Block.Filter || it is Block.Empty }
        // It repeats the heading the last one ended in.
        val lastHeading = before.lastOrNull { it is Block.Heading }
        val fresh = (if (more.firstOrNull() == lastHeading) more.drop(1) else more).filterNot { it is Block.Item && it in before }
        return fresh to parsed.next?.takeIf { it != target }
    }

    // --- Where the reader was ---

    /** The row at the top of the screen, how far it's scrolled, and how many pages it took to get there. */
    private class Spot(val key: String, val offset: Int, val pages: Int)

    private fun key(block: Block): String? = when (block) {
        is Block.Item -> block.url ?: block.title
        is Block.Post -> block.url ?: block.id
        is Block.Fold -> block.url
        else -> null
    }

    private fun spot(): Spot? {
        val list = binding?.list ?: return null
        if (page == null || formView != null) return null
        if (!list.canScrollVertically(-1)) return null
        val manager = list.layoutManager as LinearLayoutManager
        val first = manager.findFirstVisibleItemPosition().takeIf { it >= 0 } ?: return null
        // The first row that can be told apart: not a heading.
        for (at in first..manager.findLastVisibleItemPosition()) {
            val key = adapter.blocks.getOrNull(at)?.let(::key) ?: continue
            return Spot(key, manager.findViewByPosition(at)?.top ?: 0, pagesLoaded)
        }
        return null
    }

    private fun goTo(spot: Spot) {
        val at = adapter.blocks.indexOfFirst { key(it) == spot.key }.takeIf { it >= 0 } ?: return
        (binding?.list?.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(at, spot.offset)
    }

    /** [page] with as many of the ones after it as it takes to get back to [spot]. */
    private suspend fun upTo(spot: Spot, page: SitePage): SitePage {
        var result = page
        while (pagesLoaded < spot.pages && result.blocks.none { key(it) == spot.key }) {
            val target = result.next ?: break
            val (more, following) = try {
                nextPage(target, result.blocks)
            } catch (e: IOException) {
                break
            }
            result = result.copy(blocks = result.blocks + more, next = following)
            pagesLoaded++
        }
        return result
    }

    // Android may close this screen while another one covers it.
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val spot = spot() ?: restored?.second ?: return
        outState.putString(STATE_URL, url)
        outState.putString(STATE_KEY, spot.key)
        outState.putInt(STATE_OFFSET, spot.offset)
        outState.putInt(STATE_PAGES, spot.pages)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = savedInstanceState?.getString(STATE_URL) ?: return
        restored = url to Spot(savedInstanceState.getString(STATE_KEY) ?: return, savedInstanceState.getInt(STATE_OFFSET), savedInstanceState.getInt(STATE_PAGES))
    }

    private fun loadMore() {
        val page = page ?: return
        if (moreJob?.isActive == true || loadJob?.isActive == true || !hasMore() || filter.isNotEmpty()) return
        moreJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val target = next
                val fresh = if (target != null) {
                    val (more, following) = nextPage(target, blocks)
                    next = following
                    pagesLoaded++
                    more
                } else {
                    val json = client.call(page.url.substringBefore('?') + "?p=${posterPage + 1}")
                    val posters = runCatching { PageParser.posters(json, page.url) }.getOrDefault(emptyList())
                    posterPage = if (posters.isEmpty()) -1 else posterPage + 1
                    posters
                }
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
            if (block is Block.Fold) {
                fun matches(text: String) = plain(text).let { plain -> words.all { it in plain } }
                val rows = block.rows.orEmpty().filter { it is Block.Item && matches("${it.title} ${block.text}") }
                if (matches(block.text)) result += block
                else if (rows.isNotEmpty()) result += block.copy(rows = rows, isOpen = true)
                continue
            }
            val text = when (block) {
                is Block.Heading -> { heading = block; continue }
                is Block.Item -> listOf(block.title, block.subtitle, block.person?.name, block.date) + block.pills.map { it.text } + block.cells.map { it.text }
                is Block.Post -> listOf(block.title, block.person?.name, block.html)
                is Block.Switches -> listOf(block.label)
                is Block.Field -> listOf(block.label, block.html) + block.people.map { it.name }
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
    override fun onLink(link: Link) {
        if (!link.needsConfirmation || !SiteRoutes.isSite(link.url)) return SiteNavigator.open(activity, link)
        MaterialAlertDialogBuilder(requireContext())
            .setMessage(getString(R.string.page_confirm, link.label))
            .setPositiveButton(link.label) { _, _ -> run(link) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Deletes something, closes a session: done here, without a page of its own. */
    private fun run(link: Link) {
        binding?.swipe?.isRefreshing = true
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = client.page(link.url, link.post)
                SiteChanges.saved()
                formView = null
                // Still about the same list, or gone with what was on screen.
                if (result.url.substringBefore('?') == page?.url?.substringBefore('?') && page?.blocks?.none { it is Block.Form } == true) {
                    changesSeen = SiteChanges.count
                    reload()
                } else host.onSaved(result.url)
            } catch (e: IOException) {
                SiteNavigator.say(activity, getString(if (e is SiteClient.NotLoggedInException) R.string.page_error_session else R.string.page_save_failed))
            } finally {
                binding?.swipe?.isRefreshing = false
            }
        }
    }

    override fun onDownload(url: String) = SiteNavigator.download(activity, url)
    override fun onImage(url: String) = startActivity(ImageActivity.intent(requireContext(), url))
    override fun onPhoto(person: Person) {
        startActivity(ImageActivity.intent(requireContext(), person) ?: return)
    }
    override fun onReload(url: String) = load(url)

    private fun mainAction(page: SitePage) =
        page.actions.firstOrNull { !it.needsConfirmation }?.takeIf { page.blocks.none { block -> block is Block.Form } }

    // --- Forms ---

    private fun canFill(form: SiteForm) = form.isComplete &&
        form.fields.none { it is SiteForm.Text && it.kind == SiteForm.TextKind.RICH && !RichInput.canEdit(it.value) }

    private fun newForm(form: SiteForm, onSubmit: (FormView, SiteForm.Submit) -> Unit) = FormView(
        requireContext(), form, childFragmentManager, Palette.of(requireContext()), adapter.richText, viewLifecycleOwner.lifecycleScope, this,
        pickFiles = { onPicked ->
            onFilesPicked = onPicked
            filePicker.launch("*/*")
        },
        onSubmit = onSubmit,
    )

    override fun formView(block: Block.Form): View =
        formView ?: newForm(block.form) { view, submit -> send(view, submit) { host.onSaved(it) } }.also { formView = it }

    private fun send(view: FormView, submit: SiteForm.Submit, onSaved: (String) -> Unit) {
        val form = view.state.form
        view.setSending(true)
        binding?.swipe?.isRefreshing = true
        viewLifecycleOwner.lifecycleScope.launch {
            fun fail(message: String) {
                MaterialAlertDialogBuilder(requireContext()).setMessage(message).setPositiveButton(android.R.string.ok, null).show()
            }
            try {
                val answers = mutableMapOf<SiteForm.File, List<String>>()
                for ((field, files) in view.files) if (view.state.isShown(field)) answers[field] = files.map { file ->
                    val answer = try {
                        FormState.uploadAnswer(client.upload((page?.url ?: form.action).substringBefore('?') + "?", file))
                    } catch (e: IOException) {
                        null
                    }
                    answer ?: return@launch fail(getString(R.string.form_upload_failed, file.name))
                }
                val result = client.page(form.action, view.state.encode(submit, answers), form.isMultipart)
                val parsed = withContext(Dispatchers.Default) { PageParser.parse(result.html, result.url) }
                // Sent back to the same form: something in it wasn't accepted.
                val isBack = parsed.blocks.any { it is Block.Form && it.form.action.substringBefore('?') == form.action.substringBefore('?') }
                if (isBack) {
                    val reason = parsed.blocks.filterIsInstance<Block.Text>().filter { it.tone == Tone.WRONG || it.tone == Tone.WARN }
                        .joinToString("\n") { HtmlCompat.fromHtml(it.html, HtmlCompat.FROM_HTML_MODE_COMPACT).trim() }
                    return@launch fail(reason.ifEmpty { getString(R.string.form_failed) })
                }
                SiteChanges.saved()
                if (view === formView) formView = null
                leaveForm.isEnabled = false
                Toast.makeText(requireContext(), R.string.form_saved, Toast.LENGTH_SHORT).show()
                onSaved(result.url)
            } catch (e: PageParser.LoggedOutException) {
                fail(getString(R.string.page_error_session))
            } catch (e: IOException) {
                fail(getString(if (e is SiteClient.NotLoggedInException) R.string.page_error_session else R.string.form_network))
            } finally {
                view.setSending(false)
                binding?.swipe?.isRefreshing = false
            }
        }
    }

    override fun onReply(post: Block.Post) {
        val form = page?.replyForm?.takeIf(::canFill)
        if (form == null) {
            page?.let { SiteNavigator.openWeb(activity, it.url) }
            return
        }
        val reply = form.copy(fields = form.fields.map { if (it is SiteForm.Hidden && it.name == "id_mensaje") it.copy(value = post.id) else it })
        val sheet = BottomSheetDialog(requireContext())
        val view = newForm(reply) { view, submit ->
            send(view, submit) {
                sheet.dismiss()
                changesSeen = SiteChanges.count
                reload()
            }
        }
        val content = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            val gutter = (16 * resources.displayMetrics.density).toInt()
            addView(TextView(context).apply {
                text = getString(R.string.form_reply_to, post.person?.name.orEmpty())
                textSize = 18f
                setTextColor(Palette.of(context).onSurface)
                setPadding(gutter, gutter, gutter, 0)
            })
            addView(view)
        }
        sheet.setContentView(NestedScrollView(requireContext()).apply { addView(content) })
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.behavior.skipCollapsed = true
        // A stray tap outside shouldn't throw away what's written.
        sheet.setCanceledOnTouchOutside(false)
        sheet.show()
    }

    override fun onPeople(label: String, url: String) {
        if (peopleJob?.isActive == true) return
        peopleJob = viewLifecycleOwner.lifecycleScope.launch {
            binding?.swipe?.isRefreshing = true
            try {
                val loaded = client.page(url)
                val people = withContext(Dispatchers.Default) { PageParser.people(loaded.html, loaded.url) }
                if (people.isEmpty()) throw IOException("no people")
                showPeople(label, people)
            } catch (e: IOException) {
                SiteNavigator.say(activity, getString(if (e is SiteClient.NotLoggedInException) R.string.page_error_session else R.string.page_error_network))
            } finally {
                binding?.swipe?.isRefreshing = false
            }
        }
    }

    private fun showPeople(label: String, people: List<Person>) {
        val sheet = BottomSheetDialog(requireContext())
        // The ring around the role icons is the background's colour: here, the sheet's.
        val elevation = resources.getDimension(com.google.android.material.R.dimen.design_bottom_sheet_modal_elevation)
        val palette = Palette.of(requireContext()).copy(
            background = ElevationOverlayProvider(sheet.context).compositeOverlayWithThemeSurfaceColorIfNeeded(elevation),
        )
        val rows = PageAdapter(viewLifecycleOwner.lifecycleScope, palette, this)
        rows.submit(people.map { Block.Item(title = it.name, url = it.url, person = it) }, isLoadingMore = false, clampPosts = true)
        sheet.setContentView(LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            val gutter = (16 * resources.displayMetrics.density).toInt()
            addView(TextView(context).apply {
                text = getString(R.string.page_people, label, people.size)
                textSize = 18f
                setTextColor(palette.onSurface)
                setPadding(gutter, gutter, gutter, gutter / 2)
            })
            addView(RecyclerView(context).apply {
                layoutManager = LinearLayoutManager(context)
                adapter = rows
            })
        })
        sheet.show()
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
        if (page.blocks.count { it is Block.Item || it is Block.Switches || it is Block.Fold } >= MIN_ROWS_TO_FILTER) {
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
        val main = mainAction(page)
        page.actions.filter { it !== main }.forEachIndexed { i, link -> menu.add(Menu.NONE, MENU_ACTIONS + i, 1, link.label) }
        page.place.actions.forEachIndexed { i, action -> menu.add(Menu.NONE, MENU_PLACE + i, 2, action.label) }
        menu.add(Menu.NONE, MENU_SHARE, 3, R.string.share_chooser_title)
        menu.add(Menu.NONE, MENU_WEB, 4, R.string.calendar_open_web)
    }

    override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
        val page = page ?: return false
        if (isHidden) return false
        val main = mainAction(page)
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
        // Answered on the site: there is only one chance, and often a clock.
        val ANSWERED = setOf("tests", "coevaluaciones")
        const val NEWS_TIMEOUT_MS = 5_000L
        const val NEWS_PAGES = 2
        const val POSTERS = "afiches"
        const val MIN_ROWS_TO_FILTER = 12
        const val STATE_URL = "url"
        const val STATE_KEY = "spot_key"
        const val STATE_OFFSET = "spot_offset"
        const val STATE_PAGES = "spot_pages"
        const val MENU_FILTER = 2001
        const val MENU_SHARE = 2002
        const val MENU_WEB = 2003
        const val MENU_ACTIONS = 2100
        const val MENU_PLACE = 2200
        val OPEN_MESSAGE = Regex("[?&]id_mensaje=(\\d+)")
    }
}

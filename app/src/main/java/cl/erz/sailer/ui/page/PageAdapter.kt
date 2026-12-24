package cl.erz.sailer.ui.page

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import cl.erz.sailer.R
import cl.erz.sailer.page.Block
import cl.erz.sailer.page.Link
import cl.erz.sailer.page.Person
import cl.erz.sailer.page.Role
import cl.erz.sailer.page.Openings
import cl.erz.sailer.page.Part
import cl.erz.sailer.page.Pill
import cl.erz.sailer.page.Series
import cl.erz.sailer.page.Star
import cl.erz.sailer.page.Switch
import cl.erz.sailer.page.Thread
import cl.erz.sailer.page.Tone
import cl.erz.sailer.site.SiteIcons
import cl.erz.sailer.ui.theme.Palette
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.chip.ChipGroup
import com.google.android.material.switchmaterial.SwitchMaterial
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Draws a page's [Block]s as a list. */
class PageAdapter(private val scope: CoroutineScope, private val palette: Palette, private val listener: Listener) :
    RecyclerView.Adapter<PageAdapter.Holder>() {

    interface Listener {
        fun onUrl(url: String)
        fun onLink(link: Link)
        fun onDownload(url: String)
        fun onImage(url: String)
        fun onPhoto(person: Person)
        /** Runs the action and hands back the star as the site left it, or null if it failed. */
        fun onStar(star: Star, result: (Star?) -> Unit)
        fun onSwitch(switch: Switch, result: (Boolean) -> Unit)
        fun onReply(post: Block.Post)
        /** Shows everyone in the list [url] answers with. */
        fun onPeople(label: String, url: String)
        /** The page's form; always the same view, which keeps what was typed. */
        fun formView(block: Block.Form): View
        /** Opens or closes [fold]. */
        fun onFold(fold: Block.Fold)
        /** Shows [url] here instead of this page: a filter, a search. */
        fun onReload(url: String)
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view)

    var blocks: List<Block> = emptyList()
        private set
    // The replies folded under each message, by its id.
    private val folded = mutableMapOf<String, List<Block>>()
    private var isLoadingMore = false
    private var clampPosts = true
    private val expanded = mutableSetOf<Block>()
    // Which of a block's charts is on screen, if not the first.
    private val chartsShown = mutableMapOf<Block, Int>()
    // Charts that have already made their entrance.
    private val animated = mutableSetOf<Block>()
    // Which openings the blocks on screen already know about.
    private var openingsSeen = Openings.count
    private var openingsShown = Openings.count
    // The state of stars and switches changed here since the page was loaded.
    private val stars = mutableMapOf<String, Star>()
    private val switches = mutableMapOf<String, Boolean>()

    val richText = RichText(scope, palette.accentText, listener::onUrl, listener::onImage)

    fun submit(blocks: List<Block>, isLoadingMore: Boolean, clampPosts: Boolean) {
        this.blocks = blocks
        folded.clear()
        this.isLoadingMore = isLoadingMore
        this.clampPosts = clampPosts
        @Suppress("NotifyDataSetChanged") // A different page, or a different filter.
        notifyDataSetChanged()
    }

    /** The same page with some rows more or less. */
    fun update(blocks: List<Block>) {
        val old = this.blocks
        val changes = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = blocks.size
            override fun areItemsTheSame(from: Int, to: Int): Boolean {
                val (a, b) = old[from] to blocks[to]
                return if (a is Block.Fold && b is Block.Fold) a.url == b.url else a == b
            }
            override fun areContentsTheSame(from: Int, to: Int) = old[from] == blocks[to]
        })
        this.blocks = blocks
        changes.dispatchUpdatesTo(this)
    }

    fun append(more: List<Block>, isLoadingMore: Boolean) {
        val at = blocks.size
        val hadSpinner = this.isLoadingMore
        blocks = blocks + more
        this.isLoadingMore = isLoadingMore
        if (hadSpinner) notifyItemRemoved(at)
        notifyItemRangeInserted(at, more.size + if (isLoadingMore) 1 else 0)
    }

    private fun repliesTo(post: Block.Post): Int =
        folded[post.id]?.size ?: blocks.indexOf(post).let { at -> Thread.replies(blocks.map { (it as? Block.Post)?.depth ?: 0 }, at) }

    /** Hides the replies to [post], or brings them back. */
    private fun fold(post: Block.Post) {
        val at = blocks.indexOf(post).takeIf { it >= 0 } ?: return
        val hidden = folded.remove(post.id)
        if (hidden != null) {
            blocks = blocks.take(at + 1) + hidden + blocks.drop(at + 1)
            notifyItemRangeInserted(at + 1, hidden.size)
        } else {
            val count = repliesTo(post).takeIf { it > 0 } ?: return
            folded[post.id] = blocks.subList(at + 1, at + 1 + count).toList()
            blocks = blocks.take(at + 1) + blocks.drop(at + 1 + count)
            notifyItemRangeRemoved(at + 1, count)
        }
        notifyItemChanged(at)
    }

    fun forgetChanges() {
        stars.clear()
        switches.clear()
        expanded.clear()
        openingsSeen = Openings.count
        openingsShown = Openings.count
    }

    /** What's unread stops being so once opened, before the site is asked again. */
    private fun open(block: Block, url: String) {
        Openings.add(url)
        listener.onUrl(url)
        blocks.indexOf(block).takeIf { it >= 0 }?.let(::notifyItemChanged)
    }

    /** Catches up with what was opened from other screens. */
    fun showOpenings() {
        if (openingsShown == Openings.count) return
        openingsShown = Openings.count
        blocks.forEachIndexed { i, block ->
            val isOpened = when (block) {
                is Block.Item -> block.isUnread && isOpened(block.url)
                is Block.Post -> block.isUnread && isOpened(block.url)
                else -> false
            }
            if (isOpened) notifyItemChanged(i)
        }
    }

    private fun isOpened(url: String?) = url != null && Openings.isAfter(url, openingsSeen)

    /** Marks [view] with a dot beside its picture, or beside its title without one. */
    private fun bindUnread(view: View, title: TextView, isUnread: Boolean, hasPicture: Boolean) {
        view.foreground = if (!isUnread) null else LayerDrawable(arrayOf(rounded(palette.accent, DOT_DP / 2f))).apply {
            setLayerGravity(0, Gravity.TOP or Gravity.START)
            setLayerSize(0, view.dp(DOT_DP), view.dp(DOT_DP))
            setLayerInsetTop(0, view.paddingTop + view.dp(if (hasPicture) 16 else 7))
            setLayerInsetStart(0, view.paddingStart - view.dp(DOT_DP + 4))
        }
        title.contentDescription = if (isUnread) view.context.getString(R.string.page_unread, title.text) else null
    }

    override fun getItemCount() = blocks.size + if (isLoadingMore) 1 else 0

    override fun getItemViewType(position: Int): Int = when (blocks.getOrNull(position)) {
        null -> TYPE_LOADING
        is Block.Item -> TYPE_ITEM
        is Block.Post -> TYPE_POST
        is Block.Heading -> TYPE_HEADING
        is Block.Fold -> TYPE_FOLD
        is Block.Text -> TYPE_TEXT
        is Block.Empty -> TYPE_EMPTY
        is Block.Field -> TYPE_FIELD
        is Block.Profile -> TYPE_PROFILE
        is Block.Preview -> TYPE_PREVIEW
        is Block.Bar -> TYPE_BAR
        is Block.Shares -> TYPE_SHARES
        is Block.Charts -> TYPE_CHARTS
        is Block.Question -> TYPE_QUESTION
        is Block.Grade -> TYPE_GRADE
        is Block.Photos -> TYPE_PHOTOS
        is Block.Switches -> TYPE_SWITCHES
        is Block.Filter -> TYPE_FILTER
        is Block.Search -> TYPE_SEARCH
        is Block.Form -> TYPE_FORM
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val context = parent.context
        val inflater = LayoutInflater.from(context)
        val view = when (viewType) {
            TYPE_FOLD -> inflater.inflate(R.layout.item_page_fold, parent, false)
            TYPE_ITEM -> inflater.inflate(R.layout.item_page_row, parent, false)
            TYPE_POST -> inflater.inflate(R.layout.item_page_post, parent, false)
            TYPE_SHARES -> inflater.inflate(R.layout.item_page_shares, parent, false)
            TYPE_PROFILE -> inflater.inflate(R.layout.item_page_profile, parent, false)
            TYPE_PREVIEW -> FrameLayout(context).apply {
                setPadding(dp(16), dp(8), dp(16), dp(8))
                addView(MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    setText(R.string.pdf_preview)
                    isAllCaps = false
                    letterSpacing = 0f
                    minHeight = dp(48)
                    setIconResource(R.drawable.ic_visibility)
                    iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                    setTextColor(palette.accentText)
                    iconTint = android.content.res.ColorStateList.valueOf(palette.accentText)
                }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            TYPE_LOADING -> FrameLayout(context).apply {
                addView(ProgressBar(context), FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
                setPadding(0, dp(16), 0, dp(16))
            }
            TYPE_HEADING -> TextView(context).apply {
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.accentText)
                setPadding(dp(16), dp(20), dp(16), dp(6))
            }
            TYPE_TEXT -> FrameLayout(context).apply {
                addView(TextView(context).apply { textSize = 15f; setLineSpacing(0f, 1.15f) })
            }
            TYPE_EMPTY -> TextView(context).apply {
                textSize = 16f
                gravity = Gravity.CENTER
                setTextColor(palette.onSurfaceMuted)
                setPadding(dp(32), dp(64), dp(32), dp(64))
            }
            TYPE_FORM -> FrameLayout(context)
            TYPE_FILTER -> FrameLayout(context).apply { setPadding(dp(16), dp(8), dp(16), dp(4)) }
            TYPE_SEARCH -> EditText(context).apply {
                isSingleLine = true
                imeOptions = EditorInfo.IME_ACTION_SEARCH
                setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0)
                androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(this, ColorStateList.valueOf(palette.onSurfaceMuted))
                compoundDrawablePadding = dp(12)
                background = rounded(palette.withAlpha(palette.onSurface, 0.07f), 24f)
                setPadding(dp(16), dp(10), dp(16), dp(10))
            }
            else -> LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(10), dp(16), dp(10))
            }
        }
        view.layoutParams = (view.layoutParams as? ViewGroup.MarginLayoutParams ?: RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)).apply {
            width = ViewGroup.LayoutParams.MATCH_PARENT
            height = ViewGroup.LayoutParams.WRAP_CONTENT
            if (viewType == TYPE_SEARCH) setMargins(view.dp(16), view.dp(12), view.dp(16), view.dp(4))
        }
        return Holder(view)
    }

    private fun View.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val view = holder.itemView
        when (val block = blocks.getOrNull(position)) {
            null -> Unit
            is Block.Item -> bindItem(view, block, holder)
            is Block.Post -> bindPost(view, block)
            is Block.Heading -> (view as TextView).text = block.text
            is Block.Fold -> bindFold(view, block)
            is Block.Text -> bindText(view as FrameLayout, block)
            is Block.Empty -> (view as TextView).text = block.text
            is Block.Field -> bindField(view as LinearLayout, block)
            is Block.Profile -> bindProfile(view, block)
            is Block.Preview -> (view as ViewGroup).getChildAt(0).setOnClickListener {
                openPreview(it.context, block)
            }
            is Block.Bar -> bindBar(view as LinearLayout, block)
            is Block.Shares -> bindShares(view, block)
            is Block.Charts -> bindCharts(view as LinearLayout, block, holder)
            is Block.Question -> bindQuestion(view as LinearLayout, block)
            is Block.Grade -> bindGrade(view as LinearLayout, block)
            is Block.Photos -> bindPhotos(view as LinearLayout, block)
            is Block.Switches -> bindSwitches(view as LinearLayout, block)
            is Block.Filter -> bindFilter(view as FrameLayout, block)
            is Block.Search -> bindSearch(view as EditText, block)
            is Block.Form -> listener.formView(block).let { form ->
                (form.parent as? ViewGroup)?.removeView(form)
                (view as FrameLayout).removeAllViews()
                view.addView(form)
            }
        }
    }

    private fun openPreview(context: Context, preview: Block.Preview) = context.startActivity(
        if (preview.isImage) ImageActivity.intent(context, preview.url, preview.name) else PdfActivity.intent(context, preview.url, preview.name)
    )

    // --- Rows ---

    private fun bindFold(view: View, fold: Block.Fold) {
        view.findViewById<TextView>(R.id.title).apply {
            text = fold.text
            setTextColor(if (fold.isOpen) palette.accentText else palette.onSurface)
        }
        view.findViewById<View>(R.id.loading).visibility = if (fold.isLoading) View.VISIBLE else View.GONE
        view.findViewById<ImageView>(R.id.arrow).apply {
            visibility = if (fold.isLoading) View.GONE else View.VISIBLE
            imageTintList = ColorStateList.valueOf(palette.onSurfaceMuted)
            rotation = if (fold.isOpen) 180f else 0f
        }
        ViewCompat.setStateDescription(view, view.context.getString(if (fold.isOpen) R.string.menu_unfolded else R.string.menu_folded))
        view.setOnClickListener { listener.onFold(fold) }
    }

    private fun bindItem(view: View, item: Block.Item, holder: Holder) {
        view.minimumHeight = view.dp(if (item.isNested) 44 else 64)
        view.setPaddingRelative(view.dp(if (item.isNested) 32 else 16), view.dp(if (item.isNested) 8 else 12), view.paddingEnd, view.dp(if (item.isNested) 8 else 12))
        view.findViewById<TextView>(R.id.title).textSize = if (item.isNested) 14f else 16f
        val isUnread = item.isUnread && !isOpened(item.url)
        view.findViewById<TextView>(R.id.title).apply {
            text = item.title
            typeface = if (isUnread) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        val isPerson = item.person != null && item.person.name == item.title
        view.findViewById<TextView>(R.id.byline).show(listOfNotNull(item.person?.name?.takeUnless { isPerson }, item.date.ifEmpty { null }).joinToString(" · "))
        // Course lists name the teacher twice.
        view.findViewById<TextView>(R.id.subtitle).show(item.subtitle.lines().filter { it != item.person?.name }.joinToString("\n"))

        val icon = view.findViewById<ImageView>(R.id.icon)
        // Whose it is tells more than what kind of thing it is, except where kinds are mixed.
        val avatar = item.person?.avatar
        when {
            item.icon != null -> bindImage(icon, item.icon, isRound = false)
            avatar != null -> bindImage(icon, avatar, isRound = true)
            else -> icon.visibility = View.GONE
        }
        // A role on its own is a plain face: it needs less room than a photo or a logo.
        val inset = if (item.icon != null && "/cargos/" in item.icon) view.dp(5) else 0
        icon.setPadding(inset, inset, inset, inset)
        // In the history, over what was published.
        val isService = item.icon != null && "/servicios/" in item.icon
        bindRole(view, item.person?.role.takeIf { isService || (item.icon == null && avatar != null) })
        view.findViewById<View>(R.id.avatar).visibility = icon.visibility
        icon.openPhoto(item.person.takeIf { item.icon == null })
        bindUnread(view, view.findViewById(R.id.title), isUnread, hasPicture = icon.visibility == View.VISIBLE)

        bindPills(view.findViewById(R.id.pills), item.pills, item.cells.map { cell ->
            Pill(listOf(cell.label, cell.text).filter { it.isNotEmpty() }.joinToString(": "), cell.tone)
        })
        bindParts(view.findViewById(R.id.parts), item.parts)
        bindLinks(view.findViewById(R.id.links), item.links)
        view.findViewById<TextView>(R.id.value).apply {
            show(item.value?.text.orEmpty())
            // A figure stands out; a word ("Asistida") doesn't need to.
            textSize = if (item.value?.text?.any(Char::isDigit) == false) 14f else 22f
            setTextColor(toneColor(item.value?.tone ?: Tone.NONE, palette.onSurface))
            contentDescription = item.value?.let { "${it.label} ${it.text}" }
        }
        view.findViewById<TextView>(R.id.detail).apply {
            val isOpen = item in expanded && item.detail.isNotEmpty()
            visibility = if (isOpen) View.VISIBLE else View.GONE
            if (isOpen) richText.set(this, item.detail)
        }
        bindStar(view.findViewById(R.id.star), item.star)
        view.findViewById<View>(R.id.download).apply {
            visibility = if (item.download != null) View.VISIBLE else View.GONE
            setOnClickListener { item.download?.let(listener::onDownload) }
        }

        val action: (() -> Unit)? = when {
            item.url != null -> ({ open(item, item.url) })
            item.preview != null -> ({ openPreview(view.context, item.preview) })
            item.download != null -> ({ listener.onDownload(item.download) })
            item.detail.isNotEmpty() -> ({
                if (!expanded.add(item)) expanded.remove(item)
                holder.bindingAdapterPosition.takeIf { it >= 0 }?.let(::notifyItemChanged)
            })
            else -> null
        }
        view.setOnClickListener { action?.invoke() }
        view.isClickable = action != null
    }

    /** The pills above say what each part is. */
    private fun bindParts(view: LinearLayout, parts: List<Part>) {
        view.removeAllViews()
        view.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE
        view.background = rounded(palette.withAlpha(palette.onSurface, 0.10f), 4f)
        view.clipToOutline = true
        for (part in parts) view.addView(View(view.context).apply { setBackgroundColor(part.color ?: chartColor(context, part.tone)) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, part.amount).apply { marginEnd = if (part === parts.last()) 0 else view.dp(1) })
    }

    private fun bindPost(view: View, post: Block.Post) {
        val isPreview = post.url != null
        // Replies step in under what they answer (see ThreadLines, which joins them), with a smaller picture.
        val isReply = post.depth > 0
        view.setPaddingRelative(ThreadLines.start(view, post.depth), view.paddingTop, view.dp(16), if (isReply) view.dp(4) else view.dp(12))
        view.findViewById<View>(R.id.avatar).resize(view.dp(if (isReply) ThreadLines.PICTURE_DP + 4 else 40))
        view.findViewById<View>(R.id.icon).resize(view.dp(if (isReply) ThreadLines.PICTURE_DP else 36))
        view.findViewById<View>(R.id.role).resize(view.dp(if (isReply) 18 else 22))
        // Under the name, leaving room for the line that goes down from the picture.
        for (id in listOf(R.id.content, R.id.pills, R.id.links)) view.findViewById<View>(id).apply {
            layoutParams = (layoutParams as ViewGroup.MarginLayoutParams).apply { marginStart = if (isReply) view.dp(ThreadLines.PICTURE_DP + 12) else 0 }
        }
        view.findViewById<TextView>(R.id.title).apply {
            show(post.title)
            alpha = 1f
        }
        val person = post.person
        // With nobody to sit beside, the star goes next to the title instead of on a line of its own.
        val hasAuthor = person != null || post.date.isNotEmpty()
        val isStarByTitle = !hasAuthor && post.title.isNotEmpty()
        view.findViewById<View>(R.id.heading).apply {
            visibility = if (post.title.isEmpty()) View.GONE else View.VISIBLE
            layoutParams = (layoutParams as ViewGroup.MarginLayoutParams).apply {
                bottomMargin = if (isStarByTitle) -view.dp(8) else 0
            }
        }
        view.findViewById<View>(R.id.author).visibility = if (hasAuthor || (post.star != null && !isStarByTitle)) View.VISIBLE else View.GONE
        view.findViewById<TextView>(R.id.name).show(person?.name.orEmpty())
        view.findViewById<TextView>(R.id.date).show(listOfNotNull(
            view.context.getString(R.string.page_starter).takeIf { post.isByStarter },
            post.date,
            post.answers.takeIf { it.isNotEmpty() }?.let { view.context.getString(R.string.page_answers, it) },
        ).filter { it.isNotEmpty() }.joinToString(" · "))
        bindImage(view.findViewById(R.id.icon), person?.avatar, isRound = true)
        bindRole(view, person?.role.takeIf { person?.avatar != null })
        view.findViewById<View>(R.id.avatar).visibility = if (person?.avatar == null) View.GONE else View.VISIBLE
        view.findViewById<View>(R.id.icon).openPhoto(person)
        view.findViewById<View>(R.id.name).openPerson(person)
        view.findViewById<TextView>(R.id.content).apply {
            maxLines = if (isPreview && clampPosts) PREVIEW_LINES else Int.MAX_VALUE
            ellipsize = if (isPreview && clampPosts) android.text.TextUtils.TruncateAt.END else null
            visibility = if (post.html.isEmpty()) View.GONE else View.VISIBLE
            richText.set(this, post.html, interactive = !(isPreview && clampPosts))
        }
        bindPills(view.findViewById(R.id.pills), post.pills, emptyList())
        val replies = if (isReply) repliesTo(post) else 0
        bindLinks(view.findViewById(R.id.links), post.links, onReply = { listener.onReply(post) }.takeIf { post.canReply }, fold = when {
            replies == 0 -> null
            post.id in folded -> view.resources.getQuantityString(R.plurals.page_unfold, replies, replies)
            else -> view.context.getString(R.string.page_fold)
        }?.let { it to { fold(post) } })
        bindStar(view.findViewById(R.id.title_star), post.star.takeIf { isStarByTitle })
        bindStar(view.findViewById(R.id.star), post.star.takeIf { !isStarByTitle })
        view.setOnClickListener { post.url?.let { open(post, it) } }
        view.isClickable = isPreview
        val isUnread = post.isUnread && !isOpened(post.url)
        bindUnread(view, view.findViewById(if (post.title.isEmpty()) R.id.name else R.id.title), isUnread, hasPicture = post.title.isEmpty() && person?.avatar != null)
        view.setBackgroundColor(if (isUnread) palette.withAlpha(palette.accent, 0.08f) else android.graphics.Color.TRANSPARENT)
    }

    /** The photo opens itself; the profile is the name's. */
    private fun View.openPhoto(person: Person?) {
        val hasPhoto = person?.photo != null
        setOnClickListener { person?.takeIf { hasPhoto }?.let(listener::onPhoto) }
        isClickable = hasPhoto
        contentDescription = if (hasPhoto) context.getString(R.string.page_photo_of, person?.name) else null
        importantForAccessibility = if (hasPhoto) View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun View.openPerson(person: Person?) {
        setOnClickListener { person?.url?.let(listener::onUrl) }
        isClickable = person?.url != null
    }

    /** The small icon on the corner of someone's photo, cut out of it by a ring of the background. */
    private fun bindRole(view: View, role: Role?) {
        val badge = view.findViewById<ImageView>(R.id.role)
        bindImage(badge, role?.icon, isRound = false)
        badge.contentDescription = role?.name
        badge.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(palette.background)
        }
    }

    private fun bindImage(view: ImageView, url: String?, isRound: Boolean) {
        view.tag = url
        view.setImageDrawable(null)
        view.visibility = if (url == null) View.GONE else View.VISIBLE
        if (url == null) return
        scope.launch {
            val bitmap = SiteIcons.load(view.context, url, view.dp(40)) ?: return@launch
            if (view.tag != url) return@launch
            view.setImageDrawable(RoundedBitmapDrawableFactory.create(view.resources, bitmap).apply {
                if (isRound) isCircular = true else cornerRadius = view.dp(4).toFloat()
            })
        }
    }

    private fun bindStar(view: ImageButton, original: Star?) {
        view.visibility = if (original == null) View.GONE else View.VISIBLE
        if (original == null) return
        val star = stars[original.url] ?: original
        fun draw(isOn: Boolean) {
            view.setImageResource(if (isOn) R.drawable.ic_star else R.drawable.ic_star_border)
            view.imageTintList = ColorStateList.valueOf(if (isOn) palette.accentText else palette.onSurfaceMuted)
            view.contentDescription = view.context.getString(if (isOn) R.string.page_star_remove else R.string.page_star_add)
        }
        draw(star.isOn)
        view.isEnabled = true
        view.setOnClickListener {
            view.isEnabled = false
            draw(!star.isOn)
            listener.onStar(star) { result ->
                if (result != null) stars[original.url] = result
                bindStar(view, original)
            }
        }
    }

    private fun bindPills(group: ChipGroup, pills: List<Pill>, cells: List<Pill>) {
        group.removeAllViews()
        group.visibility = if (pills.isEmpty() && cells.isEmpty()) View.GONE else View.VISIBLE
        for (pill in pills + cells) {
            group.addView(TextView(group.context).apply {
                text = pill.text
                textSize = 12f
                val color = toneColor(pill.tone, palette.onSurfaceMuted)
                setTextColor(color)
                background = rounded(palette.withAlpha(if (pill.tone == Tone.NONE) palette.onSurface else color, 0.10f), 10f)
                setPadding(dp(8), dp(2), dp(8), dp(3))
                if (pill.people != null) {
                    // It opens something: larger, and in the links' colour.
                    textSize = 14f
                    gravity = Gravity.CENTER
                    minHeight = dp(36)
                    setPadding(dp(14), 0, dp(14), 0)
                    setTextColor(palette.accentText)
                    val shape = rounded(palette.withAlpha(palette.onSurface, 0.10f), 18f)
                    background = RippleDrawable(ColorStateList.valueOf(palette.withAlpha(palette.accentText, 0.24f)), shape, null)
                    contentDescription = "${context.getString(R.string.page_readers)}: ${pill.text.filter(Char::isDigit)}"
                    setOnClickListener { listener.onPeople(context.getString(R.string.page_readers), pill.people) }
                }
            })
        }
    }

    private fun bindLinks(group: ChipGroup, links: List<Link>, onReply: (() -> Unit)? = null, fold: Pair<String, () -> Unit>? = null) {
        group.removeAllViews()
        group.visibility = if (links.isEmpty() && onReply == null && fold == null) View.GONE else View.VISIBLE
        fun add(label: String, action: () -> Unit) = group.addView(Chip(group.context).apply {
            text = label
            // Not textSize: the chip would still be as wide as its usual, larger text.
            setTextAppearanceResource(R.style.TextAppearance_Sailer_Chip)
            chipBackgroundColor = ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
            chipStrokeWidth = resources.displayMetrics.density
            chipStrokeColor = ColorStateList.valueOf(palette.divider)
            setTextColor(palette.accentText)
            setOnClickListener { action() }
        })
        if (onReply != null) add(group.context.getString(R.string.page_reply), onReply)
        fold?.let { (label, action) -> add(label, action) }
        links.forEach { link -> add(link.label) { listener.onLink(link) } }
    }

    private fun View.resize(size: Int) {
        if (layoutParams.width != size) layoutParams = layoutParams.apply { width = size; height = size }
    }

    // --- Everything else ---

    private fun bindText(view: FrameLayout, block: Block.Text) {
        val text = view.getChildAt(0) as TextView
        val hasTone = block.tone != Tone.NONE
        val color = toneColor(block.tone, palette.onSurface)
        text.setTextColor(if (block.tone == Tone.WARN) palette.onWarnContainer else palette.onSurface)
        text.background = if (hasTone) rounded(if (block.tone == Tone.WARN) palette.warnContainer else palette.withAlpha(color, 0.12f), 12f) else null
        val inner = if (hasTone) view.dp(12) else 0
        text.setPadding(inner, inner, inner, inner)
        view.setPadding(view.dp(16), view.dp(8), view.dp(16), view.dp(8))
        richText.set(text, block.html)
    }

    private fun bindProfile(view: View, block: Block.Profile) {
        val person = block.person
        view.findViewById<View>(R.id.slot).background = rounded(palette.background, 5f)
        view.findViewById<TextView>(R.id.name).text = person.name
        view.findViewById<ShapeableImageView>(R.id.photo).apply {
            val large = person.largePhoto
            // Official photos are upright, like an ID's; initials come as a circle.
            layoutParams = layoutParams.apply { height = if (large != null) width * 3 / 2 else width }
            val corner = if (person.photo == null) layoutParams.width / 2f else dp(16).toFloat()
            shapeAppearanceModel = shapeAppearanceModel.withCornerSize(corner)
            visibility = if (person.avatar == null) View.GONE else View.VISIBLE
            openPhoto(person)
            tag = person
            setImageDrawable(null)
            scope.launch {
                val small = person.avatar?.let { SiteIcons.load(context, it, layoutParams.width) }
                if (tag == person && small != null) setImageBitmap(small)
                val better = large?.let { SiteIcons.loadImage(context, it, PHOTO_PX) }
                if (tag == person && better != null) setImageBitmap(better)
            }
        }
        val fields = view.findViewById<LinearLayout>(R.id.fields)
        fields.removeAllViews()
        for (field in block.fields) {
            fields.addView(LinearLayout(view.context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(20), 0, 0)
                bindField(this, field)
                for (i in 0 until childCount) (getChildAt(i) as? TextView)?.gravity = Gravity.CENTER_HORIZONTAL
            })
        }
    }

    private fun bindField(view: LinearLayout, block: Block.Field) {
        view.removeAllViews()
        view.addView(TextView(view.context).apply {
            text = block.label
            textSize = 13f
            setTextColor(palette.onSurfaceMuted)
        })
        for (person in block.people) {
            val row = LayoutInflater.from(view.context).inflate(R.layout.item_page_person, view, false)
            row.findViewById<TextView>(R.id.name).apply {
                text = person.name
                openPerson(person)
            }
            bindImage(row.findViewById(R.id.icon), person.avatar, isRound = true)
            bindRole(row, person.role.takeIf { person.avatar != null })
            row.findViewById<View>(R.id.avatar).visibility = if (person.avatar == null) View.GONE else View.VISIBLE
            row.findViewById<View>(R.id.icon).openPhoto(person)
            view.addView(row)
        }
        if (block.html.isNotEmpty()) view.addView(TextView(view.context).apply {
            textSize = 16f
            setTextColor(palette.onSurface)
            // The site's headings inside a cell are just its main text.
            richText.set(this, block.html.replace(Regex("<(/?)h1"), "<$1p").replace(Regex("<(/?)h2"), "<$1p"))
        })
        if (block.more != null) view.addView(TextView(view.context).apply {
            text = block.more.label
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            setTextColor(palette.accentText)
            setBackgroundResource(android.util.TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId)
            setOnClickListener { listener.onPeople(block.label, block.more.url) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            // Tall enough to tap, without leaving a gap below the text.
            bottomMargin = -view.paddingBottom
        })
    }

    private fun bindBar(view: LinearLayout, block: Block.Bar) {
        view.removeAllViews()
        view.addView(LinearLayout(view.context).apply {
            addView(TextView(context).apply { text = block.label; textSize = 15f; setTextColor(palette.onSurface) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(context).apply { text = block.value; textSize = 14f; setTextColor(palette.onSurfaceMuted) })
        })
        view.addView(LinearLayout(view.context).apply {
            background = rounded(palette.withAlpha(palette.onSurface, 0.10f), 4f)
            clipToOutline = true
            weightSum = 100f
            addView(View(context).apply { background = rounded(if (block.tone == Tone.OK) palette.ok else palette.accentText, 4f) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, block.percent.coerceIn(0f, 100f)))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, view.dp(8)).apply { topMargin = view.dp(6) })
    }

    private fun bindShares(view: View, block: Block.Shares) {
        view.findViewById<TextView>(R.id.value).text = block.value
        view.findViewById<TextView>(R.id.label).text = block.label
        view.findViewById<View>(R.id.chart).contentDescription = "${block.label}: ${block.value}"
        view.findViewById<TextView>(R.id.notes).show(block.notes.joinToString("\n"))
        view.findViewById<RingView>(R.id.ring).show(
            block.shares.map { RingView.Part(it.amount, chartColor(view.context, it.tone)) },
            emptyColor = palette.divider, animate = animated.add(block),
        )
        val legend = view.findViewById<LinearLayout>(R.id.legend)
        legend.removeAllViews()
        fun row(dot: Int?, label: String, value: String, isMuted: Boolean, isTotal: Boolean = false) {
            val color = if (isMuted) palette.onSurfaceMuted else palette.onSurface
            legend.addView(LinearLayout(view.context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
                if (dot != null) addView(View(context).apply { background = rounded(dot, 5f) }, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(10) })
                addView(TextView(context).apply { text = label; textSize = 14f; setTextColor(color) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(TextView(context).apply {
                    text = value
                    textSize = 14f
                    typeface = if (isMuted) Typeface.DEFAULT else Typeface.DEFAULT_BOLD
                    setTextColor(color)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
            })
            if (isTotal) legend.addView(View(view.context).apply { setBackgroundColor(palette.divider) }, legend.childCount - 1,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, view.dp(1)).apply { topMargin = view.dp(4); bottomMargin = view.dp(4) })
        }
        for (share in block.shares) row(chartColor(view.context, share.tone), share.label, share.text, isMuted = share.amount == 0f)
        block.totals.forEachIndexed { i, total -> row(null, total.label, total.text, isMuted = false, isTotal = i == 0) }
    }

    /** Not [toneColor]: the colours for text are too alike as areas, more so for whoever can't tell red from green. */
    private fun chartColor(context: Context, tone: Tone): Int = context.getColor(when (tone) {
        Tone.NONE -> R.color.chartNone
        Tone.OK -> R.color.chartOk
        Tone.WARN -> R.color.chartWarn
        Tone.WRONG -> R.color.chartWrong
        Tone.INFO -> R.color.chartInfo
    })

    private fun bindCharts(view: LinearLayout, block: Block.Charts, holder: Holder) {
        view.removeAllViews()
        val shown = chartsShown[block] ?: 0
        val chart = block.charts.getOrNull(shown) ?: return
        if (block.charts.size > 1) view.addView(ChipGroup(view.context).apply {
            isSingleSelection = true
            isSelectionRequired = true
            block.charts.forEachIndexed { i, option ->
                addView(Chip(context).apply {
                    id = View.generateViewId()
                    text = option.label
                    isCheckable = true
                    isCheckedIconVisible = false
                    isChecked = i == shown
                    chipBackgroundColor = ColorStateList.valueOf(palette.withAlpha(if (i == shown) palette.accentText else palette.onSurface, if (i == shown) 0.18f else 0.07f))
                    setTextColor(if (i == shown) palette.accentText else palette.onSurface)
                    setOnClickListener {
                        chartsShown[block] = i
                        holder.bindingAdapterPosition.takeIf { it >= 0 }?.let(::notifyItemChanged)
                    }
                })
            }
        })
        // The class in the background, the user's bar standing out.
        fun color(series: Series) = if (chart.isHistogram && series !== chart.series.last()) palette.withAlpha(palette.onSurface, 0.25f) else if (series.tone == Tone.NONE) palette.accentText else chartColor(view.context, series.tone)
        view.addView(ChartView(view.context).apply { show(chart, chart.series.map(::color), palette) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, view.dp(if (chart.isRadar) 240 else if (chart.isHistogram) 160 else 180)).apply { topMargin = view.dp(8) })
        val legend = if (chart.isHistogram) chart.series.takeLast(1).filter { it.values.any { value -> value > 0f } }.map { view.context.getString(R.string.page_your_grade) to color(it) }
            else if (chart.series.size > 1) chart.series.map { it.name to color(it) } else emptyList()
        if (legend.isNotEmpty()) view.addView(ChipGroup(view.context).apply {
            chipSpacingHorizontal = dp(16)
            for ((name, color) in legend) addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(View(context).apply { background = rounded(color, 5f) }, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(8) })
                addView(TextView(context).apply { text = name; textSize = 14f; setTextColor(palette.onSurface) })
            })
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = view.dp(8); gravity = Gravity.CENTER_HORIZONTAL })
    }

    private fun bindGrade(view: LinearLayout, block: Block.Grade) {
        view.removeAllViews()
        val context = view.context
        fun line(text: String, size: Float, color: Int, isBold: Boolean = false) = TextView(context).apply {
            show(text)
            textSize = size
            setTextColor(color)
            if (isBold) typeface = Typeface.DEFAULT_BOLD
        }
        view.addView(line(block.title, 22f, palette.onSurface, isBold = true))
        view.addView(line(listOf(block.category, block.date).filter { it.isNotEmpty() }.joinToString(" · "), 14f, palette.onSurfaceMuted))
        view.addView(ChipGroup(context).also { bindLinks(it, listOfNotNull(block.consult?.copy(label = context.getString(R.string.page_consult)))) })
        // The site knows which ones fail, in any scale.
        view.addView(line(block.value?.text.orEmpty().ifEmpty { "–" }, 64f, toneColor(block.value?.tone ?: Tone.NONE, palette.onSurface), isBold = true).apply {
            contentDescription = block.value?.let { context.getString(R.string.page_your_grade) + ": " + it.text }
        })
        view.addView(ChipGroup(context).apply {
            chipSpacingHorizontal = dp(6)
            chipSpacingVertical = dp(4)
            bindPills(this, emptyList(), block.cells.map { Pill("${it.label}: ${it.text}", it.tone) })
        })
    }

    private fun bindQuestion(view: LinearLayout, block: Block.Question) {
        view.removeAllViews()
        val context = view.context
        fun text(html: String, muted: Boolean = false) = TextView(context).apply {
            textSize = 15f
            // It would also stretch the line of an image, by a part of its height.
            if ("<img" !in html) setLineSpacing(0f, 1.15f)
            setTextColor(if (muted) palette.onSurfaceMuted else palette.onSurface)
            richText.set(this, html)
        }
        fun add(child: View, top: Int) = view.addView(child, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = view.dp(top) })
        if (block.number.isNotEmpty()) add(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = context.getString(R.string.page_question, block.number)
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.accentText)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (block.points.isNotEmpty()) addView(TextView(context).apply {
                val color = toneColor(block.tone, palette.onSurfaceMuted)
                text = block.points
                textSize = 13f
                setTextColor(color)
                background = rounded(palette.withAlpha(color, 0.12f), 10f)
                setPadding(dp(8), dp(2), dp(8), dp(3))
            })
        }, 4)
        if (block.html.isNotEmpty()) add(text(block.html), 6)
        for (option in block.options) {
            val isRight = option.points.isNotEmpty()
            val color = if (isRight) palette.ok else if (option.isChosen && block.tone == Tone.WRONG) palette.wrong else palette.onSurface
            add(LinearLayout(context).apply {
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    if (option.isChosen) setColor(palette.withAlpha(color, 0.12f))
                    setStroke(dp(1), if (isRight || option.isChosen) color else palette.divider)
                }
                addView(ImageView(context).apply {
                    if (option.isChosen) setImageResource(R.drawable.ic_check_circle) else setImageDrawable(GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setStroke(dp(2), palette.onSurfaceMuted)
                    })
                    if (option.isChosen) imageTintList = ColorStateList.valueOf(color)
                }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(12) })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(context).apply { text = option.text; textSize = 15f; setTextColor(palette.onSurface) })
                    if (isRight) addView(TextView(context).apply { text = option.points; textSize = 13f; setTextColor(palette.ok) })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                contentDescription = listOfNotNull(context.getString(R.string.page_chosen).takeIf { option.isChosen }, option.text, option.points.ifEmpty { null }).joinToString(". ")
            }, 8)
        }
        if (block.answer.isNotEmpty()) add(if (block.number.isEmpty()) text(block.answer) else text(block.answer).apply {
            background = rounded(palette.withAlpha(palette.onSurface, 0.07f), 12f)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }, 8)
        if (block.comments.isNotEmpty()) add(text(block.comments, muted = true), 8)
    }

    private fun bindPhotos(view: LinearLayout, block: Block.Photos) {
        view.removeAllViews()
        val columns = 3
        val gap = view.dp(4)
        val size = (view.resources.displayMetrics.widthPixels - view.paddingLeft - view.paddingRight - gap * 2 * columns) / columns
        view.addView(GridLayout(view.context).apply {
            columnCount = columns
            for (photo in block.photos) addView(ImageView(context).apply {
                contentDescription = photo.caption.ifEmpty { context.getString(R.string.page_photo) }
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(palette.withAlpha(palette.onSurface, 0.07f))
                setOnClickListener { listener.onImage(photo.full) }
                scope.launch { SiteIcons.load(context, photo.thumbnail, size)?.let(::setImageBitmap) }
            }, GridLayout.LayoutParams().apply { width = size; height = size; setMargins(gap, gap, gap, gap) })
        })
    }

    private fun bindSwitches(view: LinearLayout, block: Block.Switches) {
        view.removeAllViews()
        view.addView(TextView(view.context).apply { text = block.label; textSize = 16f; setTextColor(palette.onSurface) })
        for (switch in block.switches) view.addView(SwitchMaterial(view.context).apply {
            text = switch.label
            setTextColor(palette.onSurfaceMuted)
            isChecked = switches[switch.url] ?: switch.isOn
            setOnClickListener {
                isEnabled = false
                listener.onSwitch(switch) { saved ->
                    isEnabled = true
                    if (saved) switches[switch.url] = isChecked else isChecked = !isChecked
                }
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun bindFilter(view: FrameLayout, block: Block.Filter) {
        view.removeAllViews()
        val current = block.options.firstOrNull { it.isSelected } ?: block.options.firstOrNull() ?: return
        fun label(text: String) = text.ifEmpty { view.context.getString(R.string.page_filter_all) }
        view.addView(Chip(view.context).apply {
            text = label(current.label)
            chipIcon = null
            isCloseIconVisible = true
            closeIcon = androidx.appcompat.content.res.AppCompatResources.getDrawable(context, R.drawable.ic_expand_more)
            closeIconTint = ColorStateList.valueOf(palette.onSurfaceMuted)
            val pick = View.OnClickListener {
                com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                    .setSingleChoiceItems(block.options.map { label(it.label) }.toTypedArray(), block.options.indexOf(current)) { dialog, which ->
                        dialog.dismiss()
                        listener.onReload(block.options[which].url)
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
            setOnClickListener(pick)
            setOnCloseIconClickListener(pick)
        })
    }

    private fun bindSearch(view: EditText, block: Block.Search) {
        view.hint = block.hint.ifEmpty { view.context.getString(R.string.page_search) }
        view.setText(block.value)
        view.setOnEditorActionListener { _, action, event ->
            val isEnter = event?.keyCode == android.view.KeyEvent.KEYCODE_ENTER && event.action == android.view.KeyEvent.ACTION_DOWN
            if (action != EditorInfo.IME_ACTION_SEARCH && !isEnter) return@setOnEditorActionListener false
            val separator = if ('?' in block.url) "&" else "?"
            view.clearFocus()
            androidx.core.view.ViewCompat.getWindowInsetsController(view)?.hide(androidx.core.view.WindowInsetsCompat.Type.ime())
            listener.onReload("${block.url}$separator${block.parameter}=${cl.erz.sailer.page.SiteEncoding.encode(view.text.toString().trim())}")
            true
        }
    }

    // --- Bits ---

    private fun toneColor(tone: Tone, none: Int): Int = when (tone) {
        Tone.NONE -> none
        Tone.OK -> palette.ok
        Tone.WRONG -> palette.wrong
        Tone.WARN -> palette.onWarnContainer
        Tone.INFO -> palette.info
    }

    private fun TextView.show(value: String) {
        text = value
        visibility = if (value.isEmpty()) View.GONE else View.VISIBLE
    }

    private val density = android.content.res.Resources.getSystem().displayMetrics.density

    private fun rounded(color: Int, radiusDp: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp * density
    }

    private companion object {
        const val PREVIEW_LINES = 6
        const val TYPE_LOADING = 0
        const val TYPE_ITEM = 1
        const val TYPE_POST = 2
        const val TYPE_HEADING = 3
        const val TYPE_TEXT = 4
        const val TYPE_EMPTY = 5
        const val TYPE_FIELD = 6
        const val TYPE_BAR = 7
        const val TYPE_PHOTOS = 8
        const val TYPE_SWITCHES = 9
        const val TYPE_FILTER = 10
        const val TYPE_FOLD = 19
        const val TYPE_SEARCH = 11
        const val TYPE_FORM = 12
        const val TYPE_PROFILE = 13
        const val TYPE_PREVIEW = 14
        const val TYPE_SHARES = 15
        const val TYPE_CHARTS = 16
        const val TYPE_QUESTION = 17
        const val TYPE_GRADE = 18
        const val PHOTO_PX = 600
        const val DOT_DP = 8
    }
}

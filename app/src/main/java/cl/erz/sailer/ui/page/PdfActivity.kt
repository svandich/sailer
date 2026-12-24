package cl.erz.sailer.ui.page

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.view.MenuProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import cl.erz.sailer.R
import cl.erz.sailer.databinding.ActivityPdfBinding
import cl.erz.sailer.page.SiteClient
import cl.erz.sailer.ui.SailerActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException

/** A PDF of the site, without saving it. */
class PdfActivity : SailerActivity() {

    private lateinit var binding: ActivityPdfBinding
    private lateinit var url: String
    private var document: PdfDocument? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        url = intent.getStringExtra(EXTRA_URL) ?: return finish()
        binding = ActivityPdfBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = intent.getStringExtra(EXTRA_NAME).orEmpty()
        binding.toolbar.setNavigationOnClickListener { finish() }
        addMenuProvider(object : MenuProvider {
            override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
                menu.add(R.string.page_download).setIcon(R.drawable.ic_download).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            }
            override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
                SiteNavigator.download(this@PdfActivity, url)
                return true
            }
        })
        binding.retry.setOnClickListener { load() }
        load()
    }

    private fun load() {
        binding.error.visibility = View.GONE
        binding.progress.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                show(PdfDocument.load(this@PdfActivity, url))
            } catch (e: IOException) {
                binding.error.visibility = View.VISIBLE
                binding.message.setText(
                    when (e) {
                        is PdfDocument.UnreadableException -> R.string.pdf_unreadable
                        is SiteClient.NotLoggedInException -> R.string.page_error_session
                        else -> R.string.page_error_network
                    }
                )
                binding.retry.visibility = if (e is PdfDocument.UnreadableException) View.GONE else View.VISIBLE
            } finally {
                binding.progress.visibility = View.GONE
            }
        }
    }

    private fun show(document: PdfDocument) {
        this.document = document
        val manager = LinearLayoutManager(this)
        val adapter = Pages(document)
        binding.pages.layoutManager = manager
        binding.pages.adapter = adapter
        binding.pages.onZoomed = adapter::sharpen
        // Turned around: every page has another height.
        binding.pages.addOnLayoutChangeListener { view, left, _, right, _, oldLeft, _, oldRight, _ ->
            @Suppress("NotifyDataSetChanged")
            if (oldRight > oldLeft && right - left != oldRight - oldLeft) view.post { adapter.notifyDataSetChanged() }
        }
        fun count() {
            val at = if (!binding.pages.canScrollVertically(1)) manager.findLastVisibleItemPosition() else manager.findFirstVisibleItemPosition()
            if (at >= 0) supportActionBar?.subtitle = getString(R.string.pdf_page, at + 1, document.pages.size)
        }
        binding.pages.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            // Also called after each layout.
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = count()
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) adapter.sharpen()
            }
        })
    }

    override fun onDestroy() {
        document?.close()
        super.onDestroy()
    }

    private inner class Pages(private val document: PdfDocument) : RecyclerView.Adapter<Pages.Holder>() {

        inner class Holder(val image: ImageView) : RecyclerView.ViewHolder(image) {
            var job: Job? = null
            var drawnWidth = 0
        }

        override fun getItemCount() = document.pages.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(ImageView(parent.context).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            setBackgroundColor(android.graphics.Color.WHITE)
        })

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val size = document.pages[position]
            val gap = (8 * resources.displayMetrics.density).toInt()
            val width = pageWidth()
            holder.image.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (width.toLong() * size.height / size.width).toInt().coerceAtLeast(1)).apply { bottomMargin = gap }
            holder.image.contentDescription = getString(R.string.pdf_page, position + 1, document.pages.size)
            draw(holder, position)
        }

        override fun onViewRecycled(holder: Holder) {
            holder.job?.cancel()
            holder.image.setImageDrawable(null)
            holder.drawnWidth = 0
        }

        private fun pageWidth() = binding.pages.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels

        /** Draws again what's on screen if the zoom asks for more (or much less) detail. */
        fun sharpen() {
            for (i in 0 until binding.pages.childCount) {
                val holder = binding.pages.getChildViewHolder(binding.pages.getChildAt(i)) as Holder
                holder.bindingAdapterPosition.takeIf { it >= 0 }?.let { draw(holder, it) }
            }
        }

        private fun draw(holder: Holder, position: Int) {
            val width = (pageWidth() * binding.pages.zoom.coerceAtMost(MAX_DETAIL)).toInt()
            if (holder.drawnWidth == width) return
            holder.drawnWidth = width
            holder.job?.cancel()
            holder.job = lifecycleScope.launch {
                // A damaged page stays blank; the rest can still be read.
                val bitmap = try {
                    document.render(position, width)
                } catch (e: IllegalArgumentException) {
                    null
                } catch (e: OutOfMemoryError) {
                    null
                }
                if (bitmap != null) holder.image.setImageBitmap(bitmap)
            }
        }
    }

    companion object {
        private const val EXTRA_URL = "extra_url"
        private const val EXTRA_NAME = "extra_name"
        private const val MAX_DETAIL = 3f

        fun intent(context: Context, url: String, name: String): Intent =
            Intent(context, PdfActivity::class.java).putExtra(EXTRA_URL, url).putExtra(EXTRA_NAME, name)
    }
}

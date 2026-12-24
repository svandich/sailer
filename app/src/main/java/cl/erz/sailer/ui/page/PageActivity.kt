package cl.erz.sailer.ui.page

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import cl.erz.sailer.R
import cl.erz.sailer.databinding.ActivityPageBinding
import cl.erz.sailer.page.SitePage
import cl.erz.sailer.page.SiteRoutes
import cl.erz.sailer.site.SitePlace
import cl.erz.sailer.ui.CalendarActivity
import cl.erz.sailer.ui.MainActivity
import cl.erz.sailer.ui.SectionSelector

/** A page opened from another: a message, a file, someone's profile. */
class PageActivity : AppCompatActivity(), PageFragment.Host {

    private lateinit var binding: ActivityPageBinding
    private lateinit var selector: SectionSelector
    private val fragment get() = supportFragmentManager.findFragmentById(R.id.container) as PageFragment

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL)
        if (url == null) {
            finish()
            return
        }
        binding = ActivityPageBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = ""
        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        selector = SectionSelector(this, binding.toolbar) { open(it.url) }
        if (supportFragmentManager.findFragmentById(R.id.container) == null) {
            supportFragmentManager.beginTransaction().add(R.id.container, PageFragment()).commitNow()
        }
        val names = intent.getStringArrayExtra(EXTRA_POST_NAMES)
        val values = intent.getStringArrayExtra(EXTRA_POST_VALUES)
        fragment.load(url, if (names != null && values != null) names.zip(values) else null)
    }

    // Another section of the same course takes this page's place.
    private fun open(url: String) {
        if (SiteRoutes.isNative(url) && !CalendarActivity.isCalendarUrl(url)) fragment.load(url) else SiteNavigator.open(this, url)
    }

    override fun onPageShown(page: SitePage) {
        val place = page.place.copy(sections = SitePlace.withHistory(page.place.sections, getString(R.string.section_history)))
        // What the site opens in a dialog comes without a header: grade statistics.
        supportActionBar?.title = place.title.ifEmpty { getString(R.string.page_details) }
        selector.show(place)
    }

    override fun onSessionExpired(url: String) {
        startActivity(MainActivity.reloginIntent(this, url))
        finish()
    }

    override fun onNotNative(url: String) {
        if (CalendarActivity.isCalendarUrl(url)) startActivity(CalendarActivity.intent(this, url)) else SiteNavigator.openWeb(this, url)
        finish()
    }

    // The screen it was opened from loads again on its own.
    override fun onSaved(url: String) = finish()

    companion object {
        private const val EXTRA_URL = "extra_url"
        private const val EXTRA_POST_NAMES = "extra_post_names"
        private const val EXTRA_POST_VALUES = "extra_post_values"

        fun intent(context: Context, url: String, post: List<Pair<String, String>>? = null): Intent =
            Intent(context, PageActivity::class.java).putExtra(EXTRA_URL, url).apply {
                if (post != null) {
                    putExtra(EXTRA_POST_NAMES, post.map { it.first }.toTypedArray())
                    putExtra(EXTRA_POST_VALUES, post.map { it.second }.toTypedArray())
                }
            }
    }
}

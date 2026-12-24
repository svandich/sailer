package cl.erz.sailer.ui.page

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Matrix
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.ImageView
import cl.erz.sailer.ui.SailerActivity
import androidx.lifecycle.lifecycleScope
import cl.erz.sailer.R
import cl.erz.sailer.databinding.ActivityImageBinding
import cl.erz.sailer.page.Person
import cl.erz.sailer.page.SiteRoutes
import cl.erz.sailer.site.SiteIcons
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

/** A photo, a poster or a message's image, full screen: pinch or double tap to zoom. */
class ImageActivity : SailerActivity() {

    private lateinit var image: ImageView
    private val matrix = Matrix()
    private var fit = 1f
    // How wide it starts, if not as large as the screen.
    private var maxWidth = Float.MAX_VALUE

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL) ?: return finish()
        val binding = ActivityImageBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        val person = intent.getStringExtra(EXTRA_PERSON)
        supportActionBar?.title = person ?: intent.getStringExtra(EXTRA_NAME).orEmpty()
        if (person != null) maxWidth = PERSON_SIZE_DP * resources.displayMetrics.density
        binding.toolbar.setNavigationOnClickListener { finish() }
        if (SiteRoutes.isSite(url)) {
            addMenuProvider(object : androidx.core.view.MenuProvider {
                override fun onCreateMenu(menu: android.view.Menu, menuInflater: android.view.MenuInflater) {
                    menu.add(R.string.page_download).setIcon(R.drawable.ic_download).setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
                }
                override fun onMenuItemSelected(menuItem: android.view.MenuItem): Boolean {
                    SiteNavigator.download(this@ImageActivity, url)
                    return true
                }
            })
        }
        image = binding.image

        val pinch = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom(detector.scaleFactor, detector.focusX, detector.focusY)
                return true
            }
        })
        val drag = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                matrix.postTranslate(-dx, -dy)
                settle()
                return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (scale() > fit * 1.5f) center() else zoom(3f, e.x, e.y)
                return true
            }
        })
        image.setOnTouchListener { _, event ->
            pinch.onTouchEvent(event)
            if (!pinch.isInProgress) drag.onTouchEvent(event)
            true
        }
        image.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob -> if (r - l != or - ol || b - t != ob - ot) center() }

        lifecycleScope.launch {
            val bitmap = SiteIcons.loadImage(this@ImageActivity, url, 3000)
                ?: intent.getStringExtra(EXTRA_SMALL)?.let { SiteIcons.loadImage(this@ImageActivity, it, 3000) }
            if (bitmap == null) Snackbar.make(binding.root, R.string.page_error_network, Snackbar.LENGTH_INDEFINITE).show()
            else {
                image.setImageBitmap(bitmap)
                center()
            }
        }
    }

    private fun scale() = FloatArray(9).also(matrix::getValues)[Matrix.MSCALE_X]

    private fun center() {
        val drawable = image.drawable ?: return
        if (image.width == 0) return
        fit = minOf(image.width.toFloat() / drawable.intrinsicWidth, image.height.toFloat() / drawable.intrinsicHeight,
            maxWidth / drawable.intrinsicWidth)
        matrix.setScale(fit, fit)
        settle()
    }

    private fun zoom(factor: Float, x: Float, y: Float) {
        val limited = factor.coerceIn(fit / scale(), fit * 8 / scale())
        matrix.postScale(limited, limited, x, y)
        settle()
    }

    /** Keeps the image on screen: centered when smaller, without gaps when larger. */
    private fun settle() {
        val drawable = image.drawable ?: return
        val rect = android.graphics.RectF(0f, 0f, drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat())
        matrix.mapRect(rect)
        fun shift(start: Float, end: Float, size: Int) = when {
            end - start <= size -> (size - (end - start)) / 2 - start
            start > 0 -> -start
            end < size -> size - end
            else -> 0f
        }
        matrix.postTranslate(shift(rect.left, rect.right, image.width), shift(rect.top, rect.bottom, image.height))
        image.imageMatrix = matrix
        image.invalidate()
    }

    companion object {
        private const val EXTRA_URL = "extra_url"
        private const val EXTRA_PERSON = "extra_person"
        private const val EXTRA_SMALL = "extra_small"
        // People's photos are 200x300 at best, and many 80x80: across the whole screen they'd be a blur.
        private const val PERSON_SIZE_DP = 280

        private const val EXTRA_NAME = "extra_name"

        fun intent(context: Context, url: String, name: String = ""): Intent =
            Intent(context, ImageActivity::class.java).putExtra(EXTRA_URL, url).putExtra(EXTRA_NAME, name)

        /** [person]'s photo, or null without one. */
        fun intent(context: Context, person: Person): Intent? {
            val photo = person.photo ?: return null
            return intent(context, person.largePhoto ?: photo).putExtra(EXTRA_SMALL, photo).putExtra(EXTRA_PERSON, person.name)
        }
    }
}

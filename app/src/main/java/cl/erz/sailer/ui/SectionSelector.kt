package cl.erz.sailer.ui

import android.graphics.drawable.BitmapDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.ListPopupWindow
import androidx.lifecycle.lifecycleScope
import cl.erz.sailer.R
import cl.erz.sailer.databinding.ViewSectionSelectorBinding
import cl.erz.sailer.site.SiteIcons
import cl.erz.sailer.site.SitePlace
import com.google.android.material.appbar.MaterialToolbar
import kotlinx.coroutines.launch

/**
 * The toolbar's title as a dropdown: the open section ("Foro") over the course
 * it belongs to. Tapping it lists the course's sections, replacing the
 * dropdown the site shows at the top of every page.
 */
class SectionSelector(
    private val activity: AppCompatActivity,
    private val toolbar: MaterialToolbar,
    private val onSelect: (SitePlace.Section) -> Unit,
) {
    private val binding = ViewSectionSelectorBinding.inflate(LayoutInflater.from(activity), toolbar, true)
    private var popup: ListPopupWindow? = null

    init {
        binding.root.visibility = View.GONE
    }

    /** Shows [place], or the toolbar's plain title when null or without sections. */
    fun show(place: SitePlace?) {
        popup?.dismiss()
        val sections = place?.sections.orEmpty()
        val selected = sections.firstOrNull { it.isSelected }
        val visible = place != null && sections.isNotEmpty()
        activity.supportActionBar?.setDisplayShowTitleEnabled(!visible)
        binding.root.visibility = if (visible) View.VISIBLE else View.GONE
        if (place == null || !visible) return
        binding.section.text = selected?.label ?: place.title
        val sub = listOf(place.title.takeIf { selected != null }, place.subtitle).filterNot { it.isNullOrEmpty() }.joinToString(" \u00b7 ")
        binding.place.text = sub
        binding.place.visibility = if (sub.isEmpty()) View.GONE else View.VISIBLE
        binding.root.setOnClickListener { open(sections) }
    }

    private fun open(sections: List<SitePlace.Section>) {
        val density = activity.resources.displayMetrics.density
        val iconSize = (24 * density).toInt()
        val adapter = object : ArrayAdapter<SitePlace.Section>(activity, R.layout.item_section, sections) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = convertView ?: LayoutInflater.from(context).inflate(R.layout.item_section, parent, false)
                val section = sections[position]
                view.findViewById<TextView>(R.id.label).text = section.label
                view.findViewById<View>(R.id.check).visibility = if (section.isSelected) View.VISIBLE else View.INVISIBLE
                val icon = view.findViewById<ImageView>(R.id.icon)
                icon.setImageDrawable(null)
                icon.tag = section.icon
                section.icon?.let { url ->
                    activity.lifecycleScope.launch {
                        val bitmap = SiteIcons.load(activity, url, iconSize) ?: return@launch
                        if (icon.tag == url) icon.setImageDrawable(BitmapDrawable(activity.resources, bitmap))
                    }
                }
                return view
            }
        }
        popup = ListPopupWindow(activity).apply {
            anchorView = toolbar
            isModal = true
            width = toolbar.width
            setAdapter(adapter)
            setOnItemClickListener { _, _, position, _ ->
                dismiss()
                onSelect(sections[position])
            }
            show()
            setSelection(sections.indexOfFirst { it.isSelected }.coerceAtLeast(0))
        }
    }
}

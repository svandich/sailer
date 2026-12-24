package cl.erz.sailer.ui.page

import android.content.Context
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import cl.erz.sailer.R
import cl.erz.sailer.page.SiteForm
import cl.erz.sailer.ui.theme.Palette
import com.google.android.material.checkbox.MaterialCheckBox
import java.text.Normalizer

/** People to pick from, under their roles; tapping a role picks everyone in it. */
class RecipientAdapter(
    private val context: Context,
    private val palette: Palette,
    private val people: List<SiteForm.Recipient>,
    private val chosen: MutableSet<SiteForm.Recipient>,
) : RecyclerView.Adapter<RecipientAdapter.Holder>() {

    class Holder(view: TextView) : RecyclerView.ViewHolder(view)

    // Strings are roles, the rest people.
    private var rows: List<Any> = rows(people)

    private fun rows(shown: List<SiteForm.Recipient>): List<Any> =
        shown.groupBy { it.role }.flatMap { (role, members) -> listOfNotNull(role.ifEmpty { null }) + members }

    fun filter(query: String) {
        val words = plain(query).split(' ').filter { it.isNotEmpty() }
        rows = rows(people.filter { person -> plain("${person.label} ${person.role}").let { text -> words.all { it in text } } })
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
    }

    private fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

    override fun getItemCount() = rows.size
    override fun getItemViewType(position: Int) = if (rows[position] is String) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val density = context.resources.displayMetrics.density
        val view = if (viewType == 1) MaterialCheckBox(context).apply { setTextColor(palette.onSurface); textSize = 16f }
        else TextView(context).apply { setTextColor(palette.accentText); textSize = 14f; gravity = android.view.Gravity.CENTER_VERTICAL }
        view.minHeight = (48 * density).toInt()
        view.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        return Holder(view)
    }

    @Suppress("NotifyDataSetChanged")
    override fun onBindViewHolder(holder: Holder, position: Int) {
        val view = holder.itemView as TextView
        when (val row = rows[position]) {
            is String -> {
                val members = people.filter { it.role == row }
                view.text = context.getString(R.string.form_role_all, row, members.count { it in chosen }, members.size)
                view.setOnClickListener {
                    if (chosen.containsAll(members)) chosen.removeAll(members.toSet()) else chosen.addAll(members)
                    notifyDataSetChanged()
                }
            }
            is SiteForm.Recipient -> (view as MaterialCheckBox).apply {
                text = row.label
                isChecked = row in chosen
                setOnClickListener {
                    if (isChecked) chosen += row else chosen -= row
                    notifyDataSetChanged()
                }
            }
        }
    }
}

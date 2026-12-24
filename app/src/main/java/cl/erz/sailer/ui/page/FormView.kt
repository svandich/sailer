package cl.erz.sailer.ui.page

import android.content.Context
import android.content.res.ColorStateList
import android.net.Uri
import android.provider.OpenableColumns
import android.text.InputFilter
import android.text.InputType
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.FragmentManager
import cl.erz.sailer.R
import cl.erz.sailer.page.FormState
import cl.erz.sailer.page.Person
import cl.erz.sailer.page.SiteClient
import cl.erz.sailer.page.SiteForm
import cl.erz.sailer.site.SiteIcons
import cl.erz.sailer.ui.theme.Palette
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** One of the site's forms with Android's own controls. Keeps what's typed as long as it lives. */
class FormView(
    context: Context,
    private val form: SiteForm,
    private val fragmentManager: FragmentManager,
    private val palette: Palette,
    private val richText: RichText,
    private val scope: CoroutineScope,
    private val listener: PageAdapter.Listener,
    private val pickFiles: ((List<Uri>) -> Unit) -> Unit,
    private val onSubmit: (FormView, SiteForm.Submit) -> Unit,
) : LinearLayout(context) {

    val state = FormState(form)
    val files = mutableMapOf<SiteForm.File, MutableList<SiteClient.Upload>>()
    val isChanged get() = state.isChanged || files.values.any { it.isNotEmpty() }

    private class Row(val field: SiteForm.Field, val view: View, val refresh: () -> Unit)

    private val rows = mutableListOf<Row>()
    private val groupButtons = mutableMapOf<String, View>()
    private val submitButtons = mutableListOf<Pair<SiteForm.Submit, MaterialButton>>()
    private val inflater = LayoutInflater.from(context)
    private var isRefreshing = false
    // Where the next control goes: the form itself or a section's card.
    private var target: LinearLayout = this

    init {
        orientation = VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(24))
        for (field in form.fields.filter { it.group == null }) add(field)
        target = this
        for (submit in form.submits.filter { it.group == null }) addSubmit(submit)
        for (group in form.fields.mapNotNull { it.group }.distinct()) addGroup(group)
        refresh()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun addGroup(group: String) {
        val fields = form.fields.filter { it.group == group }
        val title = fields.firstOrNull { it is SiteForm.Section }?.label ?: context.getString(R.string.form_more)
        val open = MaterialButton(context, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            text = title
            isAllCaps = false
            letterSpacing = 0f
            setIconResource(R.drawable.ic_schedule)
            setTextColor(palette.accentText)
            iconTint = android.content.res.ColorStateList.valueOf(palette.accentText)
            setOnClickListener {
                state.openGroups += group
                refresh()
            }
        }
        groupButtons[group] = open
        addView(open, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        fields.forEach(::add)
        form.submits.filter { it.group == group }.forEach(::addSubmit)
    }

    private fun addSubmit(submit: SiteForm.Submit) {
        // One main button; "Probar Envío" and the like step back.
        val isMain = submit.group != null || submitButtons.isEmpty()
        val style = if (isMain) com.google.android.material.R.attr.materialButtonStyle else com.google.android.material.R.attr.materialButtonOutlinedStyle
        val button = MaterialButton(context, null, style).apply {
            text = submit.label
            isAllCaps = false
            letterSpacing = 0f
            minHeight = dp(52)
            setTextColor(if (isMain) palette.onAccent else palette.accentText)
            if (isMain) backgroundTintList = android.content.res.ColorStateList.valueOf(palette.accent)
            setOnClickListener { if (validate(submit)) onSubmit(this@FormView, submit) }
        }
        submitButtons += submit to button
        addView(button, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
    }

    private fun add(field: SiteForm.Field) {
        val (view, refresh) = when (field) {
            is SiteForm.Hidden -> return
            is SiteForm.Text -> text(field)
            is SiteForm.Choice -> if (field.isOpen && field.options.size <= MAX_OPEN) options(field) else choice(field)
            is SiteForm.Check -> check(field)
            is SiteForm.Date -> date(field)
            is SiteForm.Time -> time(field)
            is SiteForm.Recipients -> recipients(field)
            is SiteForm.File -> file(field)
            is SiteForm.Info -> info(field)
            is SiteForm.Section -> section(field) to {}
        }
        rows += Row(field, view, refresh)
        if (view.parent == null) target.addView(view)
    }

    /** A title with what it's about; the fields after it go in the same card. */
    private fun section(field: SiteForm.Section): View {
        val title = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(TextView(context).apply {
                text = field.label
                textSize = 16f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(palette.accentText)
            })
            if (field.note.isNotEmpty() && field.note != field.label) addView(note(field.note))
        }
        if (field.group != null) return title.apply { setPadding(0, dp(24), 0, dp(4)) }
        val inside = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(title)
        }
        target = inside
        return MaterialCardView(context).apply {
            setCardBackgroundColor(palette.surface)
            radius = dp(16).toFloat()
            cardElevation = 0f
            strokeColor = palette.divider
            strokeWidth = dp(1)
            addView(inside)
        }.also { addView(it, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }) }
    }

    /** Brings every control up to date: one field can change others. */
    private fun refresh() {
        if (isRefreshing) return
        isRefreshing = true
        for (row in rows) {
            row.view.visibility = if (state.isShown(row.field)) View.VISIBLE else View.GONE
            row.refresh()
        }
        groupButtons.forEach { (group, button) -> button.visibility = if (group in state.openGroups) View.GONE else View.VISIBLE }
        submitButtons.forEach { (submit, button) -> button.visibility = if (submit.group == null || submit.group in state.openGroups) View.VISIBLE else View.GONE }
        isRefreshing = false
    }

    fun setSending(isSending: Boolean) {
        submitButtons.forEach { (_, button) -> button.isEnabled = !isSending }
    }

    // --- Controls ---

    private fun label(field: SiteForm.Field) = field.label.ifEmpty { fallbackLabel(field) } +
        // Nothing to demand where there's always something picked.
        if (field.isRequired && (field as? SiteForm.Choice)?.selected.isNullOrEmpty()) " *" else ""

    private fun fallbackLabel(field: SiteForm.Field): String = context.getString(
        when (field) {
            is SiteForm.Date -> R.string.form_date
            is SiteForm.Time -> R.string.form_time
            is SiteForm.File -> R.string.form_file
            else -> R.string.form_text
        }
    )

    private fun text(field: SiteForm.Text): Pair<View, () -> Unit> {
        val layout = inflater.inflate(R.layout.form_text, this, false) as TextInputLayout
        val input = layout.editText!!
        layout.hint = label(field)
        if (field.hint.isNotEmpty()) layout.placeholderText = field.hint
        if (field.note.isNotEmpty()) layout.helperText = field.note
        val isLong = field.kind == SiteForm.TextKind.PLAIN || field.kind == SiteForm.TextKind.RICH
        input.inputType = when (field.kind) {
            SiteForm.TextKind.EMAIL -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            SiteForm.TextKind.NUMBER -> InputType.TYPE_CLASS_NUMBER
            else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or if (isLong) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
        }
        if (isLong) {
            input.minLines = 5
            input.gravity = android.view.Gravity.TOP
        }
        if (field.maxLength > 0) {
            input.filters = arrayOf(InputFilter.LengthFilter(field.maxLength))
            // Only once it matters.
            layout.counterMaxLength = field.maxLength
            fun count(length: Int) { layout.isCounterEnabled = length >= field.maxLength * 0.8 }
            count(field.value.length)
            input.doAfterTextChanged { count(it?.length ?: 0) }
        }
        input.setText(if (field.kind == SiteForm.TextKind.RICH) RichInput.fromHtml(field.value) else field.value)
        input.doAfterTextChanged {
            state[field] = if (field.kind == SiteForm.TextKind.RICH) RichInput.toHtml(it ?: "") else it.toString()
            layout.error = null
        }
        return layout to {}
    }

    private fun choice(field: SiteForm.Choice): Pair<View, () -> Unit> {
        val box = LinearLayout(context).apply { orientation = VERTICAL }
        val layout = inflater.inflate(R.layout.form_choice, box, false) as TextInputLayout
        val input = layout.editText as MaterialAutoCompleteTextView
        layout.hint = label(field)
        if (field.note.isNotEmpty()) layout.helperText = field.note
        val labels = field.options.map {
            // An empty category is just its count, "(33)".
            if (it.label.isEmpty() || it.label.startsWith("(")) "${context.getString(R.string.form_none)} ${it.label}".trim() else it.label
        }
        input.setAdapter(ArrayAdapter(context, android.R.layout.simple_list_item_1, labels))
        box.addView(layout)
        val other = inflater.inflate(R.layout.form_text, box, false) as TextInputLayout
        other.hint = context.getString(R.string.form_other)
        other.editText!!.doAfterTextChanged {
            state.setOther(field, it.toString())
            other.error = null
        }
        box.addView(other)
        input.setOnItemClickListener { _, _, position, _ ->
            state[field] = field.options[position].value
            layout.error = null
            refresh()
            if (other.visibility == View.VISIBLE) other.requestFocus()
        }
        return box to {
            input.setText(labels.getOrElse(field.options.indexOfFirst { it.value == state[field] }) { "" }, false)
            other.visibility = if (field.otherName != null && state[field] == SiteForm.OTHER) View.VISIBLE else View.GONE
        }
    }

    /** All the options in sight, each with its second line and its picture. */
    private fun options(field: SiteForm.Choice): Pair<View, () -> Unit> {
        val box = LinearLayout(context).apply { orientation = VERTICAL; setPadding(0, dp(16), 0, 0) }
        box.addView(TextView(context).apply { text = label(field); textSize = 13f; setTextColor(palette.onSurfaceMuted) })
        val buttons = field.options.map { option ->
            MaterialRadioButton(context).apply {
                text = SpannableStringBuilder(option.label).apply {
                    if (option.detail.isNotEmpty()) {
                        append("\n" + option.detail)
                        setSpan(ForegroundColorSpan(palette.onSurfaceMuted), option.label.length, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(RelativeSizeSpan(0.85f), option.label.length, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
                textSize = 16f
                minHeight = dp(if (option.image != null || option.detail.isNotEmpty()) 56 else 48)
                setPaddingRelative(dp(8), 0, 0, 0)
                setTextColor(palette.onSurface)
                setOnClickListener {
                    state[field] = option.value
                    (box.getChildAt(0) as TextView).error = null
                    this@FormView.refresh()
                }
                option.image?.let { url ->
                    scope.launch {
                        val bitmap = SiteIcons.load(context, url, dp(40)) ?: return@launch
                        val round = RoundedBitmapDrawableFactory.create(resources, bitmap).apply { isCircular = true; setBounds(0, 0, dp(40), dp(40)) }
                        setCompoundDrawablesRelative(null, null, round, null)
                    }
                }
            }
        }
        buttons.forEach { box.addView(it, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        if (field.note.isNotEmpty()) box.addView(note(field.note))
        return box to { buttons.forEachIndexed { i, button -> button.isChecked = field.options[i].value == state[field] } }
    }

    private fun note(words: String) = TextView(context).apply { text = words; textSize = 12f; setTextColor(palette.onSurfaceMuted) }

    private fun check(field: SiteForm.Check): Pair<View, () -> Unit> {
        // Something to accept is a box to tick; anything else, a setting.
        val button: CompoundButton = if (field.isRequired) MaterialCheckBox(context) else SwitchMaterial(context)
        return button.apply {
            text = label(field)
            textSize = 16f
            minHeight = dp(56)
            setTextColor(palette.onSurface)
            isChecked = field.isChecked
            setOnCheckedChangeListener { _, isChecked ->
                state[field] = if (isChecked) field.value else ""
                error = null
                refresh()
            }
        } to {}
    }

    /** A box that looks like the others but opens a picker. */
    private fun picker(field: SiteForm.Field, icon: Int, open: () -> Unit): TextInputLayout {
        val layout = inflater.inflate(R.layout.form_text, this, false) as TextInputLayout
        layout.hint = label(field)
        layout.endIconMode = TextInputLayout.END_ICON_CUSTOM
        layout.setEndIconDrawable(icon)
        layout.endIconContentDescription = label(field)
        layout.setEndIconOnClickListener { open() }
        layout.editText!!.apply {
            inputType = InputType.TYPE_NULL
            isFocusable = false
            isCursorVisible = false
            setOnClickListener { open() }
        }
        return layout
    }

    private fun date(field: SiteForm.Date): Pair<View, () -> Unit> {
        val layout = picker(field, R.drawable.ic_today) {
            if (fragmentManager.findFragmentByTag(PICKER) != null) return@picker
            val current = state.date(field) ?: LocalDate.now(FormState.ZONE)
            // The picker counts days in UTC.
            MaterialDatePicker.Builder.datePicker()
                .setTitleText(label(field))
                .setSelection(current.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
                .build()
                .apply {
                    addOnPositiveButtonClickListener {
                        state.setDate(field, Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                        this@FormView.refresh()
                    }
                }
                .show(fragmentManager, PICKER)
        }
        // "Repetir hasta" and the like can be left empty again.
        if (!field.isRequired) layout.setOnLongClickListener { state.setDate(field, null); refresh(); true }
        val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(resources.configuration.locales[0])
        return layout to {
            state.date(field)?.let { layout.error = null }
            layout.editText!!.setText(state.date(field)?.format(format).orEmpty())
        }
    }

    private fun time(field: SiteForm.Time): Pair<View, () -> Unit> {
        val layout = picker(field, R.drawable.ic_schedule) {
            if (fragmentManager.findFragmentByTag(PICKER) != null) return@picker
            val current = state.time(field) ?: LocalTime.now(FormState.ZONE).plusHours(1).withMinute(0)
            val dialog = MaterialTimePicker.Builder()
                .setTimeFormat(TimeFormat.CLOCK_24H)
                .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
                .setHour(current.hour)
                .setMinute(current.minute)
                .setTitleText(label(field))
                .build()
            dialog.addOnPositiveButtonClickListener {
                state.setTime(field, LocalTime.of(dialog.hour, dialog.minute))
                refresh()
            }
            dialog.show(fragmentManager, PICKER)
        }
        return layout to {
            state.time(field)?.let { layout.error = null }
            layout.editText!!.setText(state[field])
        }
    }

    private fun recipients(field: SiteForm.Recipients): Pair<View, () -> Unit> {
        val layout = picker(field, R.drawable.ic_expand_more) { pickRecipients(field) }
        layout.editText!!.apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            keyListener = null
        }
        return layout to {
            val chosen = field.options.filter(state::isChecked)
            if (chosen.isNotEmpty()) layout.error = null
            layout.editText!!.setText(
                if (chosen.size <= 5) chosen.joinToString(", ") { it.label }
                else resources.getQuantityString(R.plurals.form_people, chosen.size, chosen.size)
            )
        }
    }

    private fun pickRecipients(field: SiteForm.Recipients) {
        val chosen = field.options.filter(state::isChecked).toMutableSet()
        val list = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(20), 0, dp(20), 0) }
        val search = inflater.inflate(R.layout.form_text, list, false) as TextInputLayout
        search.hint = context.getString(R.string.page_search)
        val adapter = RecipientAdapter(context, palette, field.options, chosen)
        list.addView(search)
        list.addView(androidx.recyclerview.widget.RecyclerView(context).apply {
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(context)
            this.adapter = adapter
        }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        search.editText!!.apply {
            isSingleLine = true
            doAfterTextChanged { adapter.filter(it.toString()) }
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(field.label.ifEmpty { context.getString(R.string.form_people_title) })
            .setView(list)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                field.options.forEach { state.setChecked(it, it in chosen) }
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun file(field: SiteForm.File): Pair<View, () -> Unit> {
        val box = LinearLayout(context).apply { orientation = VERTICAL; setPadding(0, dp(12), 0, 0) }
        val title = TextView(context).apply { text = label(field); textSize = 13f; setTextColor(palette.onSurfaceMuted) }
        val chosen = com.google.android.material.chip.ChipGroup(context)
        val button = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(R.string.form_pick_file)
            isAllCaps = false
            letterSpacing = 0f
            setIconResource(R.drawable.ic_add)
            setTextColor(palette.accentText)
            iconTint = android.content.res.ColorStateList.valueOf(palette.accentText)
            setOnClickListener {
                pickFiles { uris ->
                    files.getOrPut(field) { mutableListOf() } += uris.map(::upload)
                    this@FormView.refresh()
                }
            }
        }
        listOf(title, chosen, button).forEach(box::addView)
        return box to {
            if (files[field].orEmpty().isNotEmpty()) title.error = null
            chosen.removeAllViews()
            for (file in files[field].orEmpty()) chosen.addView(com.google.android.material.chip.Chip(context).apply {
                text = file.name
                isCloseIconVisible = true
                setOnCloseIconClickListener {
                    files[field]?.remove(file)
                    this@FormView.refresh()
                }
            })
        }
    }

    private fun upload(uri: Uri): SiteClient.Upload {
        val resolver = context.applicationContext.contentResolver
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "archivo"
        return SiteClient.Upload("_upload[]", name, resolver.getType(uri) ?: "application/octet-stream") {
            resolver.openInputStream(uri) ?: throw java.io.IOException("can't read the file")
        }
    }

    private fun info(field: SiteForm.Info): Pair<View, () -> Unit> = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(0, dp(12), 0, dp(4))
        val words = LinearLayout(context).apply { orientation = VERTICAL }
        words.addView(TextView(context).apply { text = field.label; textSize = 13f; setTextColor(palette.onSurfaceMuted) })
        if (field.html.isNotEmpty()) words.addView(TextView(context).apply {
            textSize = 16f
            setTextColor(palette.onSurface)
            richText.set(this, field.html.replace(Regex("<(/?)h[12]"), "<$1p"))
        })
        val person = field.image?.let { Person(field.label, it, null) }
        if (person == null) addView(words)
        else addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(photo(person), LayoutParams(dp(72), if (person.largePhoto != null) dp(108) else dp(72)).apply { marginEnd = dp(16) })
            addView(words, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        })
        for (link in field.links) addView(TextView(context).apply {
            text = link.label
            textSize = 16f
            minHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(palette.onSurface)
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_chevron_right, 0)
            compoundDrawablePadding = dp(8)
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(this, ColorStateList.valueOf(palette.onSurfaceMuted))
            background = rowBackground()
            setOnClickListener { listener.onLink(link) }
        })
    } to {}

    private fun photo(person: Person) = ShapeableImageView(context).apply {
        scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
        shapeAppearanceModel = shapeAppearanceModel.withCornerSize(dp(12).toFloat())
        contentDescription = person.name
        setOnClickListener { listener.onPhoto(person) }
        scope.launch {
            val bitmap = person.largePhoto?.let { SiteIcons.loadImage(context, it, PHOTO_PX) } ?: SiteIcons.load(context, person.avatar!!, dp(108))
            bitmap?.let(::setImageBitmap)
        }
    }

    private fun rowBackground() = android.util.TypedValue().let {
        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
        androidx.core.content.ContextCompat.getDrawable(context, it.resourceId)
    }

    // --- Validation ---

    private fun validate(submit: SiteForm.Submit): Boolean {
        val missing = state.missing(submit) { files[it].orEmpty().isNotEmpty() }
        val message = context.getString(R.string.form_required)
        for (row in rows) {
            val isMissing = row.field in missing
            when (val view = row.view) {
                is TextInputLayout -> view.error = if (isMissing) message else null
                is MaterialCheckBox -> view.error = if (isMissing) message else null
                is LinearLayout -> when (row.field) {
                    is SiteForm.Choice -> if (view.getChildAt(0) is TextView) (view.getChildAt(0) as TextView).error = if (isMissing) message else null
                    else {
                        val isOther = state[row.field] == SiteForm.OTHER
                        (view.getChildAt(0) as TextInputLayout).error = if (isMissing && !isOther) message else null
                        (view.getChildAt(1) as TextInputLayout).error = if (isMissing && isOther) message else null
                    }
                    is SiteForm.File -> (view.getChildAt(0) as TextView).error = if (isMissing) message else null
                    else -> Unit
                }
            }
        }
        val first = rows.firstOrNull { it.field in missing }?.view ?: return true
        first.requestRectangleOnScreen(android.graphics.Rect(0, -dp(24), first.width, first.height))
        (first as? TextInputLayout)?.editText?.takeIf(EditText::isFocusable)?.requestFocus()
        return false
    }

    private companion object {
        const val PICKER = "form_picker"
        const val MAX_OPEN = 6
        const val PHOTO_PX = 600
    }
}

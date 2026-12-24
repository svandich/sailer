package cl.erz.sailer.page

import cl.erz.sailer.site.SitePlace

/**
 * A u-cursos.cl page as data, read from its HTML by [PageParser] and drawn
 * natively by [cl.erz.sailer.ui.page.PageFragment]. All URLs are absolute.
 */
data class SitePage(
    val url: String,
    /** The site's name for the section: "foro", "material_docente", "notas"... */
    val module: String,
    val place: SitePlace,
    val tabs: List<Tab>,
    /** The page's buttons: "Agregar Mensaje", "Descargar"... */
    val actions: List<Link>,
    val blocks: List<Block>,
    /** The next page of a paginated list. */
    val next: String?,
    /** The form a forum's "Responder" fills in, with the message's id left empty. */
    val replyForm: SiteForm?,
    /** Where the list of what's inside a compressed file is (see [Archive]). */
    val contents: String? = null,
)

data class Tab(val label: String, val url: String, val isSelected: Boolean)

/** A link, or with [post] a button that opens a page by posting to it. */
data class Link(
    val label: String,
    val url: String,
    val post: List<Pair<String, String>>? = null,
    /** Changes or deletes something: ask first. */
    val needsConfirmation: Boolean = false,
)

data class Person(val name: String, val avatar: String?, val url: String?, val role: Role? = null) {
    /** [avatar], unless it's the initials the site draws for whoever has no photo. */
    val photo: String? get() = avatar?.takeIf { isPhoto(it) }

    /** The official photo at 200x300 instead of 80x80; the ones uploaded to U-Cursos have no larger version. */
    val largePhoto: String? get() = photo?.let(OFFICIAL::find)?.let { "${it.groupValues[1]}_200${it.groupValues[2]}" }

    companion object {
        private val OFFICIAL = Regex("^(https://ucampus\\.[^/]+/.+(?<!_200))(\\.[a-z]+)$", RegexOption.IGNORE_CASE)

        fun isPhoto(avatar: String): Boolean = "/images/siglas/" !in avatar
    }
}

/** What someone is in the course ("Estudiante", "Profesor de Cátedra"), with the site's icon for it. */
data class Role(val name: String, val icon: String)

enum class Tone { NONE, OK, WARN, WRONG, INFO }

/** With [people], the address that answers with who it counts (see [PageParser.people]). */
data class Pill(val text: String, val tone: Tone = Tone.NONE, val people: String? = null)

/** A table column's value in a row. */
data class Cell(val label: String, val text: String, val tone: Tone = Tone.NONE)

/** A part of [Block.Shares]. */
data class Share(val label: String, val amount: Float, val text: String, val tone: Tone)

/** A part of [Block.Item.parts], in the site's [color] if its [tone] doesn't say which. */
data class Part(val label: String, val amount: Float, val tone: Tone = Tone.NONE, val color: Int? = null)

data class Star(val isOn: Boolean, val url: String)

sealed interface Block {
    data class Heading(val text: String) : Block

    /** A heading that hides its [rows], null until they're asked for at [url]. */
    data class Fold(val text: String, val url: String, val rows: List<Block>?, val isOpen: Boolean, val isLoading: Boolean = false) : Block
    data class Text(val html: String, val tone: Tone = Tone.NONE) : Block
    data class Empty(val text: String) : Block

    /** A list row: a material, a grade, a member, a search result... */
    data class Item(
        val title: String,
        val url: String? = null,
        val subtitle: String = "",
        val person: Person? = null,
        val date: String = "",
        val icon: String? = null,
        val pills: List<Pill> = emptyList(),
        /** The row's main figure (a grade's average, a count), shown large at its end. */
        val value: Cell? = null,
        val cells: List<Cell> = emptyList(),
        /** How a whole splits up, drawn as one bar: a class's attendance, the answers to a question. */
        val parts: List<Part> = emptyList(),
        /** More about it, shown when tapped if it has no page of its own. */
        val detail: String = "",
        val download: String? = null,
        /** What tapping it shows, if it can be seen without downloading it. */
        val preview: Preview? = null,
        val star: Star? = null,
        val isUnread: Boolean = false,
        val links: List<Link> = emptyList(),
        val grade: GradeInfo? = null,
        /** Inside a [Fold]: smaller and indented. */
        val isNested: Boolean = false,
    ) : Block

    /** The top of a grade's page; [cells] are its questions. */
    data class Grade(
        val title: String, val category: String, val date: String, val value: Cell?, val cells: List<Cell>, val consult: Link?,
    ) : Block

    /** A message: a forum's, a mail's, a blog entry or news. */
    data class Post(
        val id: String,
        val title: String,
        val url: String?,
        val person: Person?,
        val date: String,
        val html: String,
        val depth: Int = 0,
        val pills: List<Pill> = emptyList(),
        val star: Star? = null,
        val isUnread: Boolean = false,
        val links: List<Link> = emptyList(),
        val canReply: Boolean = false,
        /** In a conversation, the name of who it answers, if it isn't who started it. */
        val answers: String = "",
        /** A reply by whoever started the conversation. */
        val isByStarter: Boolean = false,
    ) : Block

    /** A row of a details table. If it lists [people], [html] is whatever else it says and [more] answers with all of them. */
    data class Field(val label: String, val html: String, val people: List<Person> = emptyList(), val more: Link? = null) : Block

    /** Who someone is: their photo and name, with what they tell about themselves. */
    data class Profile(val person: Person, val fields: List<Field>) : Block

    /** A PDF or an image that can be seen without downloading it. */
    data class Preview(val url: String, val name: String) : Block {
        private val extension get() = name.substringAfterLast('.', "").lowercase()
        val isPdf: Boolean get() = extension == "pdf"
        val isImage: Boolean get() = extension in IMAGES

        private companion object {
            val IMAGES = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")
        }
    }

    /** A poll option's share of the votes. */
    data class Bar(val label: String, val value: String, val percent: Float, val tone: Tone) : Block

    /** How a whole splits up, with its main figure: the attendance to a course. */
    data class Shares(val label: String, val value: String, val shares: List<Share>, val totals: List<Cell>, val notes: List<String>) : Block

    /** [charts] are the same thing seen in different ways, one at a time: by day, by week. */
    data class Charts(val charts: List<Chart>) : Block

    /** A question of a finished test, with what was answered. */
    data class Question(
        /** "#3"; empty for the instructions between questions. */
        val number: String,
        val html: String,
        val options: List<Answer>,
        /** What was written, if there was nothing to choose from; for instructions, the rest of them. */
        val answer: String,
        val points: String,
        val tone: Tone,
        val comments: String,
    ) : Block

    data class Photos(val photos: List<Photo>) : Block

    /** Settings the site saves as soon as they're tapped. */
    data class Switches(val label: String, val switches: List<Switch>) : Block

    /** A choice that reloads the page: a period, a category, a grade scale. */
    data class Filter(val label: String, val options: List<Tab>) : Block

    /** A search box; [url] takes the text as [parameter]. */
    data class Search(val hint: String, val value: String, val url: String, val parameter: String) : Block

    data class Form(val form: SiteForm) : Block
}

/**
 * Points along [names], as bars, or as a web with a line per series ([isRadar]).
 * [isHistogram]: how many people got each grade; the last series has the bar the user is in.
 */
data class Chart(
    val label: String, val names: List<String>, val series: List<Series>,
    val isRadar: Boolean = false, val max: Float = 0f, val isHistogram: Boolean = false,
)

data class Series(val name: String, val values: List<Float>, val tone: Tone = Tone.NONE)

/** What a grade's page needs besides its row: where the class's [statistics] are, and the form to ask about it. */
data class GradeInfo(val category: String, val statistics: String, val consult: Link?)

/** An option of a [Block.Question]; [points] is what it was worth. */
data class Answer(val text: String, val points: String, val isChosen: Boolean)

data class Photo(val thumbnail: String, val full: String, val caption: String, val url: String?)

data class Switch(val label: String, val isOn: Boolean, val url: String)

/** A form that changes something on the site. */
data class SiteForm(
    val action: String,
    val isMultipart: Boolean,
    val fields: List<Field>,
    val submits: List<Submit>,
    /** Whether everything it asks for was understood; if not, it's left to the site. */
    val isComplete: Boolean = true,
) {
    /** [group] ties it to the fields that only matter for it (see [Field.group]). */
    data class Submit(val label: String, val name: String?, val value: String, val group: String? = null)

    sealed interface Field {
        val name: String
        val label: String
        val isRequired: Boolean get() = false
        /** Fields hidden until asked for, like a mail's scheduled date. */
        val group: String? get() = null
        /** The site's explanation of it. */
        val note: String get() = ""
    }

    data class Hidden(override val name: String, val value: String) : Field {
        override val label = ""
    }

    enum class TextKind { LINE, EMAIL, NUMBER, PLAIN, RICH }

    data class Text(
        override val name: String, override val label: String, val value: String, val kind: TextKind,
        val hint: String, val maxLength: Int, override val isRequired: Boolean, override val group: String? = null,
        override val note: String = "",
    ) : Field

    /** [detail] is its second line; [image], what picking it looks like. */
    data class Option(val value: String, val label: String, val detail: String = "", val image: String? = null)

    data class Choice(
        override val name: String, override val label: String, val options: List<Option>, val selected: String?,
        /** Where the text goes when "Otro..." ([OTHER]) is picked. */
        val otherName: String?, override val isRequired: Boolean, override val group: String? = null,
        override val note: String = "",
        /** The site shows all of them at once, instead of in a menu. */
        val isOpen: Boolean = false,
    ) : Field

    data class Check(
        override val name: String, override val label: String, val value: String, val isChecked: Boolean,
        /** "Todo el día": the form's times don't apply while it's checked. */
        val hidesTimes: Boolean, override val isRequired: Boolean, override val group: String? = null,
    ) : Field

    /** A date; the site takes it as the epoch seconds of its midnight. */
    data class Date(
        override val name: String, override val label: String, val epochSeconds: Long?,
        override val isRequired: Boolean, override val group: String? = null,
    ) : Field

    /** A time of day, as "HH:mm". */
    data class Time(
        override val name: String, override val label: String, val value: String,
        override val isRequired: Boolean, override val group: String? = null,
    ) : Field

    data class Recipient(val name: String, val value: String, val label: String, val role: String, val isChecked: Boolean)

    /** Many checkboxes under one label: who a mail is for. */
    data class Recipients(
        override val name: String, override val label: String, val options: List<Recipient>,
        override val isRequired: Boolean, override val group: String? = null,
    ) : Field

    /** Files are uploaded first; [name] ("archivo[]") then takes what the site answers. */
    data class File(
        override val name: String, override val label: String, override val isRequired: Boolean, override val group: String? = null,
        /** The choice it belongs to, by name and value: "Personalizado..." */
        val onlyWith: Pair<String, String>? = null,
    ) : Field

    /** Something the form only shows. */
    data class Info(
        override val label: String, val html: String, override val group: String? = null,
        val image: String? = null, val links: List<Link> = emptyList(),
    ) : Field {
        override val name = ""
    }

    data class Section(override val label: String, override val group: String? = null, override val note: String = "") : Field {
        override val name = ""
    }

    companion object {
        const val OTHER = "+"
    }
}

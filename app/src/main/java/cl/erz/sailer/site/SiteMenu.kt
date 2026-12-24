package cl.erz.sailer.site

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * u-cursos.cl's own side menu (`#menu`: profile, contact, logout, and the Favoritos / current semester / Comunidades /
 * Instituciones lists), as read off a logged-in page by [EXTRACT_JS]. The
 * site's menu itself is hidden (see HomeActivity) and HomeActivity's native
 * drawer is built from this instead.
 *
 * Icons are either the site's image URLs (SVGs on static.u-cursos.cl, the
 * user's avatar) or, for rows the site draws with its icon font, a PNG data
 * URL of that glyph rendered by the page itself - see [Row.isGlyph].
 */
data class SiteMenu(
    val user: User?,
    val actions: List<Row>,
    val sections: List<Section>,
    val doodle: Doodle? = null,
) {
    /** The drawing the site puts up on special days, with what it's for and the page about it. */
    data class Doodle(val image: String, val title: String, val href: String?)

    data class User(val name: String, val href: String, val avatar: String?) {
        /** Their Horario; the site's menu only links it for whoever has it in Favoritos. */
        val schedule: String? get() = PERSON.find(href)?.let { "${it.value}horario/" }
    }

    /** [id] is the site's name for the list; the semesters of `cursos` share one. */
    data class Section(val title: String, val rows: List<Row>, val id: String = "")

    data class Row(
        val kind: String,
        val label: String,
        val sub: String,
        val href: String?,
        val icon: String?,
        /** [icon] is a white glyph mask, to be tinted like the app's own icons. */
        val isGlyph: Boolean,
        val isSelected: Boolean,
        /** The bubble with how much is unread ("2", "+99"), empty without one. */
        val badge: String = "",
        /** The sections with something unread, each with its own [badge]. */
        val news: List<Row> = emptyList(),
        /** Whether [news] are unfolded; the site keeps this per list, see [toggleNewsJs]. */
        val isOpen: Boolean = false,
        /** The user's groups in the course. */
        val groups: List<Row> = emptyList(),
    )

    /** This menu with the [Row.news] of the list [id] folded, or unfolded if they were. */
    fun toggleNews(id: String) = copy(sections = sections.map { section ->
        if (section.id != id) section else section.copy(rows = section.rows.map { it.copy(isOpen = !it.isOpen) })
    })

    companion object {
        // Row kinds, as set by EXTRACT_JS.
        const val KIND_LOGOUT = "logout"
        const val KIND_LINK = "link"

        /** The user's role in a group. Courses come with the role's icon; for groups the site leaves it out. */
        const val GROUP_ICON = "https://static.u-cursos.cl/images/cargos/integrante.svg"

        private val PERSON = Regex("^https://(?:www\\.)?u-cursos\\.cl/usuario/[^/]+/")
        private const val CACHE_FILE = "site_menu.json"

        fun parse(json: String): SiteMenu? = runCatching {
            val o = JSONObject(json)
            SiteMenu(
                user = o.optJSONObject("user")?.let {
                    User(it.getString("name"), it.getString("href"), it.optStringOrNull("avatar"))
                },
                actions = o.getJSONArray("actions").rows(),
                doodle = o.optJSONObject("doodle")?.let {
                    Doodle(it.getString("image"), it.optString("title"), it.optStringOrNull("href"))
                },
                sections = o.getJSONArray("sections").let { a ->
                    (0 until a.length()).map { i ->
                        val s = a.getJSONObject(i)
                        Section(s.getString("title"), s.getJSONArray("rows").rows(), s.optString("id"))
                    }
                },
            )
        }.getOrNull()

        private fun JSONArray.rows(): List<Row> = (0 until length()).map { i ->
            val r = getJSONObject(i)
            Row(
                kind = r.optString("kind", KIND_LINK),
                label = r.getString("label"),
                sub = r.optString("sub"),
                href = r.optStringOrNull("href"),
                icon = r.optStringOrNull("icon"),
                isGlyph = r.optBoolean("glyph"),
                isSelected = r.optBoolean("sel"),
                badge = r.optString("badge"),
                news = r.optJSONArray("news")?.rows().orEmpty(),
                isOpen = r.optBoolean("open"),
                groups = r.optJSONArray("groups")?.rows().orEmpty(),
            )
        }

        private fun JSONObject.optStringOrNull(name: String): String? =
            if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }

        /** The last menu seen, so the drawer is filled in before the first page loads. */
        fun readCache(context: Context): String? =
            runCatching { File(context.cacheDir, CACHE_FILE).readText() }.getOrNull()

        fun writeCache(context: Context, json: String) {
            runCatching { File(context.cacheDir, CACHE_FILE).writeText(json) }
        }

        fun clearCache(context: Context) {
            File(context.cacheDir, CACHE_FILE).delete()
        }

        /**
         * Reads `#menu` and posts it as JSON through the `sailerBridge` object
         * HomeActivity injects. Icon-font glyphs (a `::before` with the site's
         * Font Awesome) are drawn onto a canvas by the page, which already
         * has that font, once it's loaded - the menu is hidden, so it may not
         * be yet.
         */
        const val EXTRACT_JS = """
            (function() {
                var menu = document.getElementById('menu');
                if (!menu || !window.sailerBridge) return;
                var jobs = [];
                // Not String.trim(): the site overrides it with one that keeps trailing spaces.
                function text(el) { return el ? el.textContent.replace(/\s+/g, ' ').replace(/^ | $/g, '') : ''; }
                function glyphOf(el) {
                    var els = el ? [el].concat([].slice.call(el.querySelectorAll('*'))) : [];
                    for (var i = 0; i < els.length; i++) {
                        var s = getComputedStyle(els[i], '::before');
                        var c = (s.content || '').replace(/^["']|["']$/g, '');
                        if (c && c !== 'none' && c !== 'normal') return { c: c, font: s.fontStyle + ' ' + s.fontWeight + ' 96px ' + s.fontFamily };
                    }
                    return null;
                }
                function render(g) {
                    return document.fonts.load(g.font, g.c).catch(function() {}).then(function() {
                        var cv = document.createElement('canvas');
                        cv.width = cv.height = 128;
                        var ctx = cv.getContext('2d');
                        ctx.font = g.font;
                        ctx.fillStyle = '#fff';
                        var m = ctx.measureText(g.c);
                        ctx.fillText(g.c,
                            64 - (m.actualBoundingBoxRight - m.actualBoundingBoxLeft) / 2,
                            64 + (m.actualBoundingBoxAscent - m.actualBoundingBoxDescent) / 2);
                        return cv.toDataURL('image/png');
                    });
                }
                function row(kind, label, href, glyphEl, img, extra) {
                    var r = { kind: kind, label: label, href: href || null, icon: img ? img.src : null, glyph: false };
                    for (var k in extra) r[k] = extra[k];
                    var g = !r.icon && glyphOf(glyphEl);
                    if (g) jobs.push(render(g).then(function(d) { r.icon = d; r.glyph = true; }));
                    return r;
                }
                // Without the bubble some have inside.
                function name(el) {
                    if (!el) return '';
                    var copy = el.cloneNode(true);
                    [].forEach.call(copy.querySelectorAll('.nuevo'), function(n) { n.remove(); });
                    return text(copy);
                }
                // An <li>'s link, its bubble (a link of its own, or a span) and the lists hanging from it.
                function item(li) {
                    var a = li.querySelector(':scope > a:not(.nuevo)');
                    if (!a) return null;
                    var h = a.querySelector('h1');
                    // A favorite of a section that's gone links to "?source=favs", that is, to any page it's on.
                    var dead = /^\?/.test(a.getAttribute('href') || '');
                    var news = li.querySelector(':scope > ul.nuevos');
                    return row('link', text(h && h.querySelector('span:not(.nuevo)')) || name(h) || name(a), dead ? null : a.href, null, h && h.querySelector('img'), {
                        sub: text(a.querySelector('h2')),
                        sel: li.classList.contains('sel'),
                        badge: text(li.querySelector(':scope > .nuevo') || a.querySelector('.nuevo')),
                        open: !!news && news.classList.contains('active'),
                        news: [].map.call(news ? news.querySelectorAll(':scope > li > a') : [], function(n) {
                            // Either "Foro (6)" or "Foro <span>6</span>".
                            var count = text(n.querySelector('.nuevo')), label = name(n);
                            var both = !count && /^(.*\S) ?\((\+?\d+)\)$/.exec(label);
                            return row('link', both ? both[1] : label, n.href, null, null, { badge: both ? both[2] : count });
                        }),
                        groups: items(li.querySelectorAll(':scope > .grupos > ul > li'))
                    });
                }
                function items(lis) { return [].map.call(lis, item).filter(Boolean); }
                var out = { user: null, actions: [], sections: [], doodle: null };
                var dd = document.getElementById('doodle');
                var drawing = dd && /url\(["']?([^"')]+)/.exec(getComputedStyle(dd).backgroundImage);
                if (drawing) out.doodle = { image: drawing[1], title: dd.title, href: dd.href || null };
                var p = menu.querySelector('#widget_perfil a');
                if (p) {
                    var av = p.querySelector('img');
                    out.user = { name: text(p), href: p.href, avatar: av ? av.src : null };
                }
                [['li.contact a', 'link'], ['li.logout a', 'logout']].forEach(function(s) {
                    var a = menu.querySelector(s[0]);
                    if (a) out.actions.push(row(s[1], text(a), a.href, a));
                });
                // A list's div can hold several <h1>/<ul> pairs (#cursos has one per
                // semester, e.g. Verano 2026 then Primavera 2026): each <h1> starts a section.
                [].forEach.call(menu.querySelectorAll('#modulos > div'), function(d) {
                    var section = null;
                    [].forEach.call(d.children, function(c) {
                        if (c.tagName === 'H1') {
                            section = { id: d.id, title: name(c), rows: [] };
                            out.sections.push(section);
                        } else if (c.tagName === 'UL') {
                            if (!section) out.sections.push(section = { id: d.id, title: '', rows: [] });
                            section.rows = section.rows.concat(items(c.querySelectorAll(':scope > li')));
                        }
                    });
                });
                out.sections = out.sections.filter(function(s) { return s.rows.length; });
                Promise.all(jobs).then(function() { sailerBridge.postMessage(JSON.stringify(out)); });
            })();
        """

        /** Folds or unfolds a list's news on the site too, as its bubbles do, and reads the menu again. */
        fun toggleNewsJs(id: String) = "if (window.kernel) { kernel.badgeToggle(${JSONObject.quote(id)}); $EXTRACT_JS }"

        /** What [REFRESH_JS] posts instead of a menu when it can't get one. */
        const val REFRESH_FAILED = "menu:failed"
        const val REFRESH_LOGGED_OUT = "menu:loggedOut"

        /**
         * Puts the menu and doodle of a freshly fetched page in the current
         * one, then reads them as usual. The page itself isn't reloaded: it
         * may have something half written.
         */
        const val REFRESH_JS = """
            fetch('/', { credentials: 'same-origin', cache: 'no-store', signal: AbortSignal.timeout(15000) }).then(function(r) {
                if (!r.ok) throw new Error(r.status);
                var charset = /charset=([^;]+)/i.exec(r.headers.get('content-type') || '');
                return r.arrayBuffer().then(function(b) {
                    return new TextDecoder(charset ? charset[1].trim() : document.characterSet).decode(b);
                });
            }).then(function(html) {
                var fresh = new DOMParser().parseFromString(html, 'text/html');
                if (!fresh.querySelector('#menu li.logout')) {
                    sailerBridge.postMessage('$REFRESH_LOGGED_OUT');
                    return;
                }
                ['menu', 'doodle'].forEach(function(id) {
                    var old = document.getElementById(id), now = fresh.getElementById(id);
                    if (now) now = document.adoptNode(now);
                    if (old && now) old.replaceWith(now);
                    else if (now) document.body.appendChild(now);
                    else if (old) old.remove();
                });
                $EXTRACT_JS
            }).catch(function() { sailerBridge.postMessage('$REFRESH_FAILED'); });
        """
    }
}

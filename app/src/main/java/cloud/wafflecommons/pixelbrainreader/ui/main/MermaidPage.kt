package cloud.wafflecommons.pixelbrainreader.ui.main

import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream

/**
 * The two pages that draw Mermaid diagrams (Step 7, owner decision D3): the bundled
 * `assets/mermaid/mermaid.min.js` (Mermaid 12.2.0, MIT, from the npm tarball whose integrity was
 * checked; SHA-256 a8a6a6f8…c3b9f), a diagram's source as a script string, and nothing else.
 * Mermaid runs with `securityLevel: 'strict'` (labels are sanitized, no click handlers).
 */
internal object MermaidPage {
    const val BASE_URL = "file:///android_asset/mermaid/"
    const val SCRIPT_URL = BASE_URL + "mermaid.min.js"

    /** The most a picture holds: 16 MB in memory, and a side every phone's graphics can draw. */
    private const val MAX_PIXELS = 4_000_000
    private const val MAX_SIDE = 8_192

    /** The page's width for the diagrams that fill it, in the note and full screen. */
    private const val PAGE_WIDTH = 600
    private const val MIN_PAGE_WIDTH = 480
    private const val WIDTH_STEP = 40

    /**
     * What the pages may load: the page itself (WebView requests it as a `data:` URL, and so are the
     * pictures it makes) and the bundled script. Everything else, any scheme, is refused.
     */
    fun allows(url: String): Boolean = url == SCRIPT_URL || url.startsWith("data:")

    /** [source] as a JS string literal that can't close the script element nor break the line. */
    fun jsString(source: String): String = Json.encodeToString(String.serializer(), source)
        .replace("<", "\\u003c")
        .replace("\u2028", "\\u2028")
        .replace("\u2029", "\\u2029")

    /** "flowchart", "sequenceDiagram", "gantt"…: the first word past the frontmatter, comments and directives. */
    fun kindOf(source: String): String {
        val lines = source.lines().map { it.trim() }.dropWhile { it.isEmpty() }
        val end = if (lines.firstOrNull() == "---") lines.drop(1).indexOf("---") else -1
        return lines.drop(if (end < 0) 0 else end + 2)
            .firstOrNull { it.isNotEmpty() && !it.startsWith("%%") && !it.startsWith("---") }
            ?.substringBefore(' ')
            ?.ifEmpty { null } ?: "diagram"
    }

    /** What a diagram is, for its reader: "Flowchart", "Sequence diagram"… */
    fun nameOf(source: String): String {
        val kind = kindOf(source).substringBefore(':').removeSuffix("-beta").removeSuffix("-v2").lowercase()
        return NAMES[kind] ?: if (kind.startsWith("c4")) "C4 diagram" else "Diagram"
    }

    /** What TalkBack says of it: its kind, and its title when its author gave one. */
    fun describe(source: String): String {
        val title = source.lineSequence().firstNotNullOfOrNull { TITLE.matchEntire(it.trim())?.groupValues?.get(1) }
        return listOfNotNull(nameOf(source), title?.trim('"', '\'', ' ')?.ifEmpty { null }).joinToString(": ")
    }

    /**
     * How wide a page [source] is laid out on, for [room] dp of note: a Gantt or a bar chart fills its
     * page, so it gets the note's width (in steps, a few dp don't redraw it); every other kind has a
     * width of its own.
     */
    fun widthFor(source: String, room: Float): Int =
        if (nameOf(source) in FILLS_ITS_PAGE) (room.toInt() / WIDTH_STEP * WIDTH_STEP).coerceAtLeast(MIN_PAGE_WIDTH) else PAGE_WIDTH

    /** The full-screen page: one diagram as lines and text, sharp however far it is zoomed. */
    fun html(source: String, style: MermaidStyle): String = """
        <!doctype html>
        <html><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1, minimum-scale=0.5, maximum-scale=8, user-scalable=yes">
        <style>html,body{margin:0;background:${style.page};color:${style.text};font-family:sans-serif}#d{padding:16px}#e{padding:16px;white-space:pre-wrap}</style>
        <script src="mermaid.min.js"></script>
        </head><body><div id="d"></div><div id="e">Drawing…</div>
        <script>$LEGIBLE
        (function () {
          var source = ${jsString(source)};
          var note = document.getElementById('e');
          function fail(e) { note.textContent = 'Could not draw this diagram: ' + (e && e.message ? e.message : e); }
          try {
            mermaid.initialize(${style.config});
            mermaid.render('diagram', source).then(function (r) {
              note.textContent = '';
              document.getElementById('d').innerHTML = r.svg;
              legible(document.querySelector('#d svg'), ${jsString(style.text)}, ${jsString(style.page)});
            }).catch(fail);
          } catch (e) { fail(e); }
        })();
        </script>
        </body></html>
    """.trimIndent()

    /**
     * Every word readable where it stands. Mermaid writes some words in one colour over several
     * backgrounds, and an author who colours a box ("style A fill:#ffd9b3") rarely gives its words one:
     * `legible` finds what is painted behind each word, across its width, and gives those that can't be
     * read the note's text or page colour, whichever reads best there.
     */
    private const val LEGIBLE: String = """
        function legible(svg, ink, page) {
          function rgb(text) {
            var found = /rgba?\(([^)]+)\)/.exec(text);
            if (!found) return null;
            var p = found[1].split(/[\s,\/]+/).map(Number);
            return [p[0], p[1], p[2], p.length > 3 ? p[3] : 1];
          }
          function light(c) {
            return [0.2126, 0.7152, 0.0722].reduce(function (sum, share, i) {
              var v = c[i] / 255;
              return sum + share * (v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
            }, 0);
          }
          function contrast(a, b) {
            var x = light(a), y = light(b);
            return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
          }
          function over(top, under) {
            return [0, 1, 2].map(function (i) { return top[i] * top[3] + under[i] * (1 - top[3]); });
          }
          function asRgb(value) { svg.style.color = value; return rgb(getComputedStyle(svg).color); }
          var inks = [ink, page].map(function (value) { return { value: value, rgb: asRgb(value) }; }), painted = [];
          svg.style.color = ink;
          svg.querySelectorAll('*').forEach(function (el) {
            var box = el.getBoundingClientRect();
            if (!box.width || !box.height) return;
            var style = getComputedStyle(el), drawn = el instanceof SVGElement;
            var fill = rgb(drawn ? (el.isPointInFill ? style.fill : '') : style.backgroundColor);
            if (fill) {
              if (drawn) fill[3] *= Number(style.fillOpacity);
              for (var up = el; up !== svg; up = up.parentNode) fill[3] *= Number(getComputedStyle(up).opacity);
              if (fill[3] > 0) painted.push({ box: box, shape: drawn ? el : null, back: drawn ? el.getScreenCTM().inverse() : null, colour: fill });
            }
            var words = Array.prototype.some.call(el.childNodes, function (n) { return n.nodeType === 3 && n.data.trim(); });
            // A sequence's numbers stand on a line's marker, not found here: Mermaid's own pair is right.
            if (!words || el.classList.contains('sequenceNumber')) return;
            var y = box.top + box.height / 2;
            var spots = [0.1, 0.3, 0.5, 0.7, 0.9].map(function (part) { return { x: box.left + box.width * part, behind: inks[1].rgb }; });
            painted.forEach(function (p) {
              if (y < p.box.top || y > p.box.bottom) return;
              spots.forEach(function (spot) {
                if (spot.x < p.box.left || spot.x > p.box.right) return;
                if (p.shape && !p.shape.isPointInFill(new DOMPoint(spot.x, y).matrixTransform(p.back))) return;
                spot.behind = over(p.colour, spot.behind);
              });
            });
            var reads = function (colour) {
              return spots.reduce(function (sum, spot) { return sum + Math.min(4.5, contrast(over(colour, spot.behind), spot.behind)); }, 0);
            };
            var own = rgb(drawn ? style.fill : style.color);
            var best = inks.reduce(function (a, b) { return reads(b.rgb) > reads(a.rgb) ? b : a; });
            if (own && reads(best.rgb) > reads(own) + 0.1) el.style.setProperty(drawn ? 'fill' : 'color', best.value, 'important');
          });
        }"""

    /**
     * The hidden page (15.0): it stays open and turns one diagram after the other into a picture.
     * The app asks with [draw] and reads with [take]; the page has no way to call the app.
     */
    val PAINTER: String = """
        <!doctype html>
        <html><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <style>html,body{margin:0;font-family:sans-serif}body>div{position:absolute;left:0;top:0}</style>
        <script src="mermaid.min.js"></script>
        </head><body>
        <script>$LEGIBLE
        (function () {
          var current = 0, answer = null;
          window.isReady = function () { return typeof mermaid !== 'undefined'; };
          window.take = function (id) { var a = id === current ? answer : null; if (a) answer = null; return a; };
          window.draw = function (id, source, config, width, sharpness, maxPixels, maxSide) {
            // A place of its own: a drawing given up halfway ends beside the next one and leaves it alone.
            var host = document.createElement('div');
            function done(a) { host.remove(); if (id === current) answer = a; }
            function fail(e) { done({ error: String(e && e.message ? e.message : e) }); }
            current = id; answer = null;
            document.body.appendChild(host); host.style.width = width + 'px';
            config.xyChart = { width: width, height: Math.round(width * 0.62) };
            try {
              mermaid.initialize(config);
              mermaid.render('d' + id, source, host).then(function (r) {
                host.innerHTML = r.svg;
                var svg = host.querySelector('svg'), box = svg.viewBox.baseVal, shown = svg.getBoundingClientRect();
                var w = (box && box.width) || shown.width, h = (box && box.height) || shown.height;
                if (!(w > 0 && h > 0)) { fail('nothing to draw'); return; }
                svg.setAttribute('width', w); svg.setAttribute('height', h);
                svg.style.maxWidth = 'none';
                legible(svg, config.themeVariables.textColor, config.themeVariables.background);
                var text = new XMLSerializer().serializeToString(svg);
                var k = Math.min(sharpness, Math.sqrt(maxPixels / (w * h)), maxSide / Math.max(w, h));
                var picture = new Image();
                picture.onload = function () {
                  try {
                    var canvas = document.createElement('canvas');
                    canvas.width = Math.max(1, Math.floor(w * k)); canvas.height = Math.max(1, Math.floor(h * k));
                    canvas.getContext('2d').drawImage(picture, 0, 0, canvas.width, canvas.height);
                    var url = canvas.toDataURL('image/png');
                    canvas.width = canvas.height = 0;
                    done({ width: w, height: h, png: url.substring(url.indexOf(',') + 1) });
                  } catch (e) { fail(e); }
                };
                picture.onerror = function () { fail('its picture could not be made'); };
                picture.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(text);
              }).catch(fail);
            } catch (e) { fail(e); }
          };
        })();
        </script>
        </body></html>
    """.trimIndent()

    const val IS_READY = "window.isReady ? isReady() : false"

    /** The call that starts drawing [request] as number [id]. */
    fun draw(id: Int, request: MermaidRequest): String =
        "draw($id, ${jsString(request.source)}, ${request.style.config}, ${request.width}, ${request.sharpness}, $MAX_PIXELS, $MAX_SIDE)"

    /** The call that reads what came of drawing number [id]: null while it is at work. */
    fun take(id: Int): String = "take($id)"

    // A title as Mermaid's kinds write it; "title --> next" is a flowchart's box, not a title.
    private val TITLE = Regex("""(?:accTitle\s*:|title\s*:|(?:pie(?:\s+showData)?\s+)?title\s)\s*([\p{L}\p{N}"'(].*)""")

    private val NAMES = mapOf(
        "flowchart" to "Flowchart", "graph" to "Flowchart",
        "sequencediagram" to "Sequence diagram", "classdiagram" to "Class diagram", "statediagram" to "State diagram",
        "erdiagram" to "Entity relationship diagram", "gantt" to "Gantt chart", "pie" to "Pie chart",
        "mindmap" to "Mind map", "timeline" to "Timeline", "gitgraph" to "Git graph", "journey" to "User journey",
        "quadrantchart" to "Quadrant chart", "xychart" to "Bar and line chart", "kanban" to "Kanban board",
        "sankey" to "Sankey diagram", "block" to "Block diagram", "architecture" to "Architecture diagram",
        "requirementdiagram" to "Requirement diagram", "packet" to "Packet diagram", "radar" to "Radar chart", "treemap" to "Treemap"
    )

    private val FILLS_ITS_PAGE = setOf("Gantt chart", "Bar and line chart")
}

/** A diagram to draw as a picture: on a page [width] dp wide, [sharpness] pixels to a dp. */
internal data class MermaidRequest(val source: String, val style: MermaidStyle, val width: Int, val sharpness: Float)

/**
 * Nothing but the bundled script: every other request gets a 403 and no page ever navigates.
 * [onGone]: the system reclaimed the page's process (memory); without an answer to that call it
 * would close the whole app.
 */
internal class OfflineMermaidClient(private val onGone: (WebView) -> Unit) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
        if (MermaidPage.allows(request.url.toString())) null
        else WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        onGone(view)
        return true
    }
}

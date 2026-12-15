package com.autoclic.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Qué hace un perfil. */
enum class Mode(val emoji: String, val title: String) {
    TAP("👆", "Toque"),
    DOUBLE_TAP("✌️", "Doble toque"),
    LONG_PRESS("✋", "Mantener"),
    SWIPE("↕️", "Deslizar"),
    GUARD("🛡️", "Anti-AFK"),
    RECORDED("⏺️", "Grabación"),
    ROUTINE("📋", "Rutina"),
}

/** Tipos de paso de una rutina. */
enum class StepKind(val emoji: String, val title: String) {
    CHAT("💬", "Escribir en el chat"),
    MOVE("🕹️", "Moverse"),
    CIRCLE("🔄", "Girar en círculos"),
    TAP("👆", "Tocar un botón"),
    REC("⏺️", "Reproducir grabación"),
}

/**
 * Un paso de la rutina: espera [waitSec] y luego hace la acción.
 * - CHAT: abre el chat, escribe [text] y lo envía (el chat se cierra al enviar).
 * - MOVE: mantiene el joystick hacia [dir] durante [ms].
 * - TAP: toca el círculo [marker] ("tap1", "tap2"…); si [ms] > 0 lo mantiene presionado.
 * - REC: reproduce la grabación del perfil (⏺ Grabar), útil para animaciones.
 */
class RStep(
    var kind: StepKind = StepKind.CHAT,
    var waitSec: Int = 300,
    var waitMaxSec: Int = 0,          // si es mayor que waitSec, la espera es al azar entre ambos
    var text: String = "",
    var dir: Dir = Dir.LEFT,
    var ms: Int = 2000,
    var marker: String = "",
    var msMax: Int = 0,               // moverse/círculos: si es mayor que ms, dura al azar entre ambos
    var circle: Int = 0,              // 0 = girar en el mismo lugar, 1 = círculo pequeño, 2 = círculo grande
) {
    val randomDur get() = msMax > ms
    private fun durText() = if (randomDur) "${fmtDur(ms)} a ${fmtDur(msMax)}" else fmtDur(ms)
    private fun fmtDur(v: Int) = if (v >= 60_000 && v % 1000 == 0) fmtInterval(v / 1000) else fmtMs(v)
    fun label(): String = when (kind) {
        StepKind.CHAT -> "Escribir \"${text.ifBlank { "…" }}\""
        StepKind.MOVE -> "Moverse ${dir.arrow} ${durText()}"
        StepKind.CIRCLE -> "${CIRCLE_NAMES[circle.coerceIn(0, 2)]} ${durText()}"
        StepKind.TAP -> "Tocar \"${markerTitle(marker)}\"" + if (ms > 0) " (mantener ${fmtMs(ms)})" else ""
        StepKind.REC -> "Reproducir la grabación"
    }

    val randomWait get() = waitMaxSec > waitSec
    fun waitText() = if (randomWait) "${fmtInterval(waitSec)} a ${fmtInterval(waitMaxSec)} (al azar)" else fmtInterval(waitSec)

    fun toJson(): JSONObject = JSONObject().put("kind", kind.name).put("waitSec", waitSec).put("waitMaxSec", waitMaxSec).put("text", text)
        .put("dir", dir.name).put("ms", ms).put("marker", marker).put("msMax", msMax).put("circle", circle)

    companion object {
        fun fromJson(o: JSONObject) = RStep(
            kind = runCatching { StepKind.valueOf(o.optString("kind")) }.getOrDefault(StepKind.CHAT),
            waitSec = o.optInt("waitSec", 300), waitMaxSec = o.optInt("waitMaxSec", 0), text = o.optString("text"),
            dir = runCatching { Dir.valueOf(o.optString("dir")) }.getOrDefault(Dir.LEFT),
            ms = o.optInt("ms", 2000), marker = o.optString("marker"), msMax = o.optInt("msMax", 0), circle = o.optInt("circle", 0),
        )
        val CIRCLE_NAMES = listOf("Vuelta en el lugar", "Círculo pequeño", "Círculo grande")
        fun markerTitle(m: String) = if (m.startsWith("tap")) "Botón ${m.removePrefix("tap")}" else m
    }
}

fun fmtMs(ms: Int) = if (ms % 1000 == 0) "${ms / 1000} s" else "%.1f s".format(ms / 1000f)

/** Dirección (deslizar, joystick, esquina). */
enum class Dir(val arrow: String, val dx: Float, val dy: Float) {
    UP("↑", 0f, -1f), DOWN("↓", 0f, 1f), LEFT("←", -1f, 0f), RIGHT("→", 1f, 0f), CUSTOM("1→2", 0f, 0f);
}

class Profile(
    var id: String = UUID.randomUUID().toString(),
    var name: String = "Nuevo perfil",
    var mode: Mode = Mode.TAP,
    // Tiempo
    var intervalSec: Int = 600,
    var jitterPct: Int = 25,
    var offsetPx: Int = 0,
    var maxRepeats: Int = 0,
    var firstNow: Boolean = false,
    // Toque / mantener / deslizar
    var longPressMs: Int = 1000,
    var swipeDir: Dir = Dir.UP,
    var swipeMs: Int = 400,
    // Anti-AFK
    var gSteps: Boolean = true,
    var gStepMs: Int = 900,
    var gCamera: Boolean = true,
    var gButton: Boolean = false,
    var gCommands: Boolean = false,
    var commands: String = "",
    var needSend: Boolean = false,
    var gAnchor: Boolean = false,
    var anchorDir: Dir = Dir.UP,
    var anchorMs: Int = 3000,
    var joySizeDp: Int = 60,
    // Grabación
    var recording: List<Group> = emptyList(),
    // Rutina: pasos en orden; se repite routineLoops veces (0 = sin fin) o hasta routineMaxMin minutos (0 = sin límite)
    var routine: MutableList<RStep> = mutableListOf(),
    var routineLoops: Int = 0,
    var routineMaxMin: Int = 0,
    // Juego
    var gamePkg: String = "",
    var gameLabel: String = "",
    var reopen: Boolean = true,
    var reopenAfterMin: Int = 3,
    var reconnectWaitSec: Int = 20,
    var reconnect: List<Group> = emptyList(),
    // Detectar desconexión del servidor (comparando una zona de la pantalla)
    var dcOn: Boolean = false,
    var dcScreens: MutableList<DcScreen> = mutableListOf(),   // pantallas marcadas, cada una con su acción
    var dcEverySec: Int = 20,
    var dcMin: Int = 80,                       // parecido mínimo (%) para decir "desconectado"
    // Horario: solo funciona entre schedFrom y schedTo (minutos del día) los días marcados
    var schedOn: Boolean = false,
    var schedFrom: Int = 18 * 60,
    var schedTo: Int = 3 * 60,
    var schedDays: Int = 0b1111111,            // bit 0 = lunes … bit 6 = domingo
    // Pantalla
    var keepScreenOn: Boolean = true,
    var dimScreen: Boolean = false,
    var takeControlMin: Int = 10,
    // Posición de los círculos por nombre: [x, y] de la ventana y [ancho, alto] de la pantalla al guardarla
    var markers: MutableMap<String, IntArray> = mutableMapOf(),
    // Solo se ve en la zona privada (con usuario y contraseña)
    var priv: Boolean = false,
) {
    val hasDcRef get() = dcScreens.isNotEmpty()

    /** ¿Está dentro del horario en este momento? (Si el horario cruza la medianoche, cuenta el día en que empezó.) */
    fun inSchedule(now: java.util.Calendar = java.util.Calendar.getInstance()): Boolean {
        if (!schedOn) return true
        val m = now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE)
        val dow = (now.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7          // lunes = 0
        fun day(d: Int) = schedDays and (1 shl ((d + 7) % 7)) != 0
        return when {
            schedFrom == schedTo -> day(dow)
            schedFrom < schedTo -> m in schedFrom until schedTo && day(dow)
            m >= schedFrom -> day(dow)
            m < schedTo -> day(dow - 1)
            else -> false
        }
    }

    fun schedText(): String {
        val names = listOf("L", "M", "X", "J", "V", "S", "D")
        val days = if (schedDays == 0b1111111) "todos los días"
        else names.filterIndexed { i, _ -> schedDays and (1 shl i) != 0 }.joinToString(" ")
        return "${hhmm(schedFrom)} a ${hhmm(schedTo)} · $days"
    }

    val commandList get() = commands.lines().map { it.trim() }.filter { it.isNotEmpty() }

    /** Círculos que hay que colocar en pantalla para este perfil. */
    fun neededMarkers(): List<String> = when (mode) {
        Mode.TAP, Mode.DOUBLE_TAP, Mode.LONG_PRESS -> listOf("p1")
        Mode.SWIPE -> if (swipeDir == Dir.CUSTOM) listOf("p1", "p2") else listOf("p1")
        Mode.GUARD -> buildList {
            if (gSteps || gAnchor) add("joy")
            if (gCamera) add("cam")
            if (gButton) add("btn")
            if (gCommands) { add("chat"); if (needSend) add("send") }
        }
        Mode.RECORDED -> emptyList()
        Mode.ROUTINE -> buildList {
            if (routine.any { it.kind == StepKind.MOVE || it.kind == StepKind.CIRCLE }) add("joy")
            if (routine.any { it.kind == StepKind.CHAT }) { add("chat"); if (needSend) add("send") }
            routine.filter { it.kind == StepKind.TAP && it.marker.isNotEmpty() }.map { it.marker }.distinct().forEach { add(it) }
        }
    }

    /** Nombre libre para el círculo de un paso "Tocar un botón". */
    fun newTapMarker(): String {
        val used = routine.mapNotNull { it.marker.removePrefix("tap").toIntOrNull() }
        return "tap${(used.maxOrNull() ?: 0) + 1}"
    }

    /** Duración de una vuelta completa de la rutina, en segundos (solo las esperas). */
    fun routineLapSec() = routine.sumOf { if (it.randomWait) (it.waitSec + it.waitMaxSec) / 2 else it.waitSec }

    fun summary(): String {
        val what = when (mode) {
            Mode.GUARD -> "Anti-AFK"
            Mode.SWIPE -> "Deslizar ${swipeDir.arrow}"
            Mode.RECORDED -> "Grabación (${recording.size} pasos)"
            Mode.ROUTINE -> "Rutina (${routine.size} pasos)"
            else -> mode.title
        }
        if (mode == Mode.ROUTINE) {
            val game = if (gamePkg.isNotEmpty()) " · $gameLabel" else ""
            val loops = if (routineLoops == 0) "sin fin" else "${routineLoops}×"
            return "$what · vuelta ${fmtInterval(routineLapSec())} · $loops$game"
        }
        val game = if (gamePkg.isNotEmpty()) " · $gameLabel" else ""
        val sched = if (schedOn) " · ${hhmm(schedFrom)}–${hhmm(schedTo)}" else ""
        return "$what · cada ${fmtInterval(intervalSec)}$game$sched"
    }

    fun copy(): Profile = fromJson(toJson())

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("mode", mode.name)
        put("intervalSec", intervalSec); put("jitterPct", jitterPct); put("offsetPx", offsetPx)
        put("maxRepeats", maxRepeats); put("firstNow", firstNow)
        put("longPressMs", longPressMs); put("swipeDir", swipeDir.name); put("swipeMs", swipeMs)
        put("gSteps", gSteps); put("gStepMs", gStepMs); put("gCamera", gCamera); put("gButton", gButton)
        put("gCommands", gCommands); put("commands", commands); put("needSend", needSend)
        put("gAnchor", gAnchor); put("anchorDir", anchorDir.name); put("anchorMs", anchorMs)
        put("joySizeDp", joySizeDp)
        put("recording", groupsToJson(recording))
        put("priv", priv)
        put("routine", JSONArray().also { a -> routine.forEach { a.put(it.toJson()) } })
        put("routineLoops", routineLoops); put("routineMaxMin", routineMaxMin)
        put("gamePkg", gamePkg); put("gameLabel", gameLabel); put("reopen", reopen)
        put("reopenAfterMin", reopenAfterMin); put("reconnectWaitSec", reconnectWaitSec)
        put("reconnect", groupsToJson(reconnect))
        put("dcOn", dcOn); put("dcEverySec", dcEverySec); put("dcMin", dcMin)
        put("dcScreens", JSONArray().also { a -> dcScreens.forEach { a.put(it.toJson()) } })
        put("schedOn", schedOn); put("schedFrom", schedFrom); put("schedTo", schedTo); put("schedDays", schedDays)
        put("keepScreenOn", keepScreenOn); put("dimScreen", dimScreen); put("takeControlMin", takeControlMin)
        put("markers", JSONObject().also { m -> markers.forEach { (k, v) -> m.put(k, JSONArray().also { a -> v.forEach { a.put(it) } }) } })
    }

    companion object {
        fun fromJson(o: JSONObject): Profile {
            val d = Profile()
            return Profile(
                id = o.optString("id", d.id),
                name = o.optString("name", d.name),
                mode = enumOr(o.optString("mode"), d.mode),
                intervalSec = o.optInt("intervalSec", d.intervalSec),
                jitterPct = o.optInt("jitterPct", d.jitterPct),
                offsetPx = o.optInt("offsetPx", d.offsetPx),
                maxRepeats = o.optInt("maxRepeats", d.maxRepeats),
                firstNow = o.optBoolean("firstNow", d.firstNow),
                longPressMs = o.optInt("longPressMs", d.longPressMs),
                swipeDir = enumOr(o.optString("swipeDir"), d.swipeDir),
                swipeMs = o.optInt("swipeMs", d.swipeMs),
                gSteps = o.optBoolean("gSteps", d.gSteps),
                gStepMs = o.optInt("gStepMs", d.gStepMs),
                gCamera = o.optBoolean("gCamera", d.gCamera),
                gButton = o.optBoolean("gButton", d.gButton),
                gCommands = o.optBoolean("gCommands", d.gCommands),
                commands = o.optString("commands", d.commands),
                needSend = o.optBoolean("needSend", d.needSend),
                gAnchor = o.optBoolean("gAnchor", d.gAnchor),
                anchorDir = enumOr(o.optString("anchorDir"), d.anchorDir),
                anchorMs = o.optInt("anchorMs", d.anchorMs),
                joySizeDp = o.optInt("joySizeDp", d.joySizeDp),
                recording = groupsFromJson(o.optJSONArray("recording")),
                routine = (o.optJSONArray("routine") ?: JSONArray()).let { a ->
                    (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { RStep.fromJson(it) } }.toMutableList()
                },
                routineLoops = o.optInt("routineLoops", 0),
                priv = o.optBoolean("priv", false),
                routineMaxMin = o.optInt("routineMaxMin", 0),
                gamePkg = o.optString("gamePkg", ""),
                gameLabel = o.optString("gameLabel", ""),
                reopen = o.optBoolean("reopen", d.reopen),
                reopenAfterMin = o.optInt("reopenAfterMin", d.reopenAfterMin),
                reconnectWaitSec = o.optInt("reconnectWaitSec", d.reconnectWaitSec),
                reconnect = groupsFromJson(o.optJSONArray("reconnect")),
                dcOn = o.optBoolean("dcOn", d.dcOn),
                dcScreens = DcScreen.listFrom(o),
                dcEverySec = o.optInt("dcEverySec", d.dcEverySec),
                dcMin = o.optInt("dcMin", d.dcMin),
                schedOn = o.optBoolean("schedOn", d.schedOn),
                schedFrom = o.optInt("schedFrom", d.schedFrom),
                schedTo = o.optInt("schedTo", d.schedTo),
                schedDays = o.optInt("schedDays", d.schedDays),
                keepScreenOn = o.optBoolean("keepScreenOn", d.keepScreenOn),
                dimScreen = o.optBoolean("dimScreen", d.dimScreen),
                takeControlMin = o.optInt("takeControlMin", d.takeControlMin),
                markers = mutableMapOf<String, IntArray>().also { m ->
                    val mo = o.optJSONObject("markers") ?: return@also
                    mo.keys().forEach { k ->
                        val a = mo.optJSONArray(k) ?: return@forEach
                        m[k] = IntArray(a.length()) { a.optInt(it) }
                    }
                },
            )
        }

        private inline fun <reified T : Enum<T>> enumOr(name: String?, def: T): T =
            runCatching { enumValueOf<T>(name ?: "") }.getOrDefault(def)

        fun groupsToJson(groups: List<Group>) = JSONArray().also { arr ->
            groups.forEach { g ->
                val tracks = JSONArray()
                g.tracks.forEach { t ->
                    val pts = JSONArray()
                    t.pts.forEach { p -> pts.put(p.t); pts.put(p.x.toDouble()); pts.put(p.y.toDouble()) }
                    tracks.put(pts)
                }
                arr.put(JSONObject().put("w", g.delayMs).put("t", tracks))
            }
        }

        fun groupsFromJson(arr: JSONArray?): List<Group> {
            if (arr == null) return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val ta = o.optJSONArray("t") ?: return@mapNotNull null
                val tracks = (0 until ta.length()).mapNotNull { j ->
                    val p = ta.optJSONArray(j) ?: return@mapNotNull null
                    val pts = (0 until p.length() / 3).map { k ->
                        TP(p.getLong(k * 3), p.getDouble(k * 3 + 1).toFloat(), p.getDouble(k * 3 + 2).toFloat())
                    }
                    if (pts.isEmpty()) null else Track(pts)
                }
                if (tracks.isEmpty()) null else Group(o.optLong("w"), tracks)
            }
        }

        /** Plantillas para crear perfiles nuevos. */
        const val SAMP_BORED_NAME = "SA-MP · Aburrida"
        const val SAMP_CIRCLES_NAME = "SA-MP · Caminar en círculos"

        /** Versión de los perfiles de la zona privada: si sube, se actualizan los que ya estaban guardados. */
        const val PRESET_VERSION = 2

        /**
         * Perfil privado de SA-MP: el personaje da UNA vuelta corta (unos 2 segundos) y espera
         * entre 3 y 40 minutos al azar (a veces 3, a veces 10, 20, 40…). Sin fin.
         */
        fun sampCircles() = Profile(
            name = SAMP_CIRCLES_NAME, mode = Mode.ROUTINE, priv = true,
            routine = sampCirclesSteps(),
            routineLoops = 0, routineMaxMin = 0, firstNow = true,
            reopen = true, reopenAfterMin = 3,
        )

        fun sampCirclesSteps() = mutableListOf(
            RStep(kind = StepKind.CIRCLE, waitSec = 3 * 60, waitMaxSec = 40 * 60, ms = 2000, msMax = 2600, circle = 0),
        )

        /** Perfiles que trae la zona privada. */
        fun privatePresets() = listOf(sampBored(), sampCircles())

        /**
         * Perfil privado de SA-MP: cada 30 a 60 minutos (al azar) camina en círculos unos segundos
         * y escribe en el chat "estoy aburrida, no sé qué hacer". Se repite sin fin.
         */
        fun sampBored() = Profile(
            name = SAMP_BORED_NAME, mode = Mode.ROUTINE, priv = true,
            routine = mutableListOf(
                RStep(kind = StepKind.CIRCLE, waitSec = 30 * 60, waitMaxSec = 60 * 60, ms = 8000),
                RStep(kind = StepKind.CHAT, waitSec = 2, waitMaxSec = 6, text = "estoy aburrida, no sé qué hacer"),
            ),
            routineLoops = 0, routineMaxMin = 0,
            reopen = true, reopenAfterMin = 3,
        )

        fun template(mode: Mode): Profile = when (mode) {
            Mode.GUARD -> Profile(name = "Anti-AFK", mode = Mode.GUARD, intervalSec = 180, jitterPct = 35)
            Mode.SWIPE -> Profile(name = "Deslizar", mode = Mode.SWIPE, intervalSec = 30, swipeDir = Dir.UP)
            Mode.RECORDED -> Profile(name = "Mi grabación", mode = Mode.RECORDED, intervalSec = 300)
            else -> Profile(name = mode.title, mode = mode, intervalSec = 600)
        }
    }
}

/** Qué hacer cuando aparece una pantalla marcada. */
enum class DcAction(val emoji: String, val label: String, val desc: String) {
    RECONNECT("🔁", "Reconectar", "Repite tus toques de reconexión"),
    STOP("⛔", "Detener y avisar", "Para todo y te avisa (ej. baneo o expulsión)"),
    ALERT("🔔", "Solo avisar", "Te avisa y sigue funcionando"),
}

/** Una pantalla marcada (desconexión, expulsión, baneo…) y qué hacer al verla. */
class DcScreen(
    var id: String = UUID.randomUUID().toString(),
    var name: String = "Desconexión",
    var rect: FloatArray = floatArrayOf(0f, 0f, 1f, 1f),  // zona l, t, r, b (0..1)
    var ref: String = "",                                 // miniatura (Vision.encode)
    var land: Boolean = true,                             // la captura era horizontal
    var action: DcAction = DcAction.RECONNECT,
) {
    fun rectF() = android.graphics.RectF(rect[0], rect[1], rect[2], rect[3])

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("ref", ref).put("land", land)
        .put("action", action.name).put("rect", JSONArray().also { a -> rect.forEach { a.put(it.toDouble()) } })

    companion object {
        fun fromJson(o: JSONObject): DcScreen? {
            val r = o.optJSONArray("rect") ?: return null
            if (r.length() != 4 || o.optString("ref").isEmpty()) return null
            return DcScreen(o.optString("id", UUID.randomUUID().toString()), o.optString("name", "Pantalla"),
                FloatArray(4) { r.optDouble(it).toFloat() }, o.optString("ref"), o.optBoolean("land", true),
                runCatching { DcAction.valueOf(o.optString("action")) }.getOrDefault(DcAction.RECONNECT))
        }

        /** Lee la lista; si el perfil es de la versión 2.1/2.2 (una sola pantalla), la convierte. */
        fun listFrom(o: JSONObject): MutableList<DcScreen> {
            o.optJSONArray("dcScreens")?.let { a ->
                return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { fromJson(it) } }.toMutableList()
            }
            val ref = o.optString("dcRef", ""); val r = o.optJSONArray("dcRect")
            if (ref.isNotEmpty() && r != null && r.length() == 4) {
                return mutableListOf(DcScreen(name = "Desconexión", rect = FloatArray(4) { r.optDouble(it).toFloat() },
                    ref = ref, land = o.optBoolean("dcLand", true)))
            }
            return mutableListOf()
        }
    }
}

fun hhmm(min: Int) = "%02d:%02d".format(min / 60, min % 60)

fun fmtInterval(sec: Int): String = when {
    sec < 60 -> "$sec s"
    sec < 3600 -> if (sec % 60 == 0) "${sec / 60} min" else "${sec / 60} min ${sec % 60} s"
    else -> if (sec % 3600 == 0) "${sec / 3600} h" else "${sec / 3600} h ${(sec % 3600) / 60} min"
}

/** Guarda los perfiles en el teléfono (SharedPreferences, en JSON). */
object Store {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("autoclic2", Context.MODE_PRIVATE)

    /** Perfiles para mostrar: los privados solo con [includePrivate] (zona privada abierta). */
    fun all(ctx: Context, includePrivate: Boolean = false): MutableList<Profile> =
        raw(ctx).filter { includePrivate || !it.priv }.toMutableList()

    fun private(ctx: Context): List<Profile> = raw(ctx).filter { it.priv }

    private fun raw(ctx: Context): MutableList<Profile> {
        val raw = prefs(ctx).getString("profiles", "[]")
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map { Profile.fromJson(a.getJSONObject(it)) }.toMutableList()
        }.getOrDefault(mutableListOf())
    }

    private fun saveAll(ctx: Context, list: List<Profile>) {
        val a = JSONArray(); list.forEach { a.put(it.toJson()) }
        prefs(ctx).edit().putString("profiles", a.toString()).apply()
    }

    fun get(ctx: Context, id: String) = raw(ctx).firstOrNull { it.id == id }

    fun save(ctx: Context, p: Profile) {
        val list = raw(ctx)
        val i = list.indexOfFirst { it.id == p.id }
        if (i >= 0) list[i] = p else list.add(p)
        saveAll(ctx, list)
    }

    fun delete(ctx: Context, id: String) = saveAll(ctx, raw(ctx).filter { it.id != id })

    /** Archivo para pasar perfiles a otro teléfono (incluye círculos, grabaciones y pantallas marcadas). */
    fun exportJson(list: List<Profile>): String = JSONObject()
        .put("app", "AutoClic").put("format", 1)
        .put("profiles", JSONArray().also { a -> list.forEach { a.put(it.toJson()) } })
        .toString(2)

    fun parseExport(text: String): List<Profile> {
        val o = JSONObject(text)
        if (o.optString("app") != "AutoClic") return emptyList()
        val a = o.optJSONArray("profiles") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { runCatching { Profile.fromJson(it).also { p -> p.priv = false } }.getOrNull() } }
    }

    // Actualizaciones
    fun updCheck(c: Context) = prefs(c).getBoolean("upd_check", true)
    fun setUpdCheck(c: Context, v: Boolean) = prefs(c).edit().putBoolean("upd_check", v).apply()
    fun updAuto(c: Context) = prefs(c).getBoolean("upd_auto", false)
    fun setUpdAuto(c: Context, v: Boolean) = prefs(c).edit().putBoolean("upd_auto", v).apply()
    fun updLatest(c: Context) = prefs(c).getString("upd_latest", "") ?: ""
    fun setUpdLatest(c: Context, v: String) = prefs(c).edit().putString("upd_latest", v).apply()
    fun updNotified(c: Context) = prefs(c).getString("upd_notified", "") ?: ""
    fun setUpdNotified(c: Context, v: String) = prefs(c).edit().putString("upd_notified", v).apply()
    fun updChecked(c: Context) = prefs(c).getLong("upd_checked", 0L)
    fun setUpdChecked(c: Context, v: Long) = prefs(c).edit().putLong("upd_checked", v).apply()

    /** Perfil que estaba funcionando (para reanudarlo si el sistema cierra la app). */
    fun runningId(ctx: Context) = prefs(ctx).getString("running", "") ?: ""
    fun setRunning(ctx: Context, id: String) = prefs(ctx).edit().putString("running", id).apply()

    /** Tema: 0 = como el sistema, 1 = claro, 2 = oscuro. */
    fun theme(ctx: Context) = prefs(ctx).getInt("theme", 0)
    fun setTheme(ctx: Context, v: Int) = prefs(ctx).edit().putInt("theme", v).apply()

    /** Último perfil iniciado (para el botón grande de la pantalla principal). */
    fun lastId(ctx: Context) = prefs(ctx).getString("last", "") ?: ""
    fun setLast(ctx: Context, id: String) = prefs(ctx).edit().putString("last", id).apply()

    /** Pasos de "Preparar el teléfono" que no se pueden comprobar solos. */
    fun presetVersion(ctx: Context) = prefs(ctx).getInt("preset_version", 1)
    fun setPresetVersion(ctx: Context, v: Int) = prefs(ctx).edit().putInt("preset_version", v).apply()

    fun mark(ctx: Context, key: String) = prefs(ctx).getBoolean("setup_$key", false)
    fun setMark(ctx: Context, key: String, v: Boolean) = prefs(ctx).edit().putBoolean("setup_$key", v).apply()
}

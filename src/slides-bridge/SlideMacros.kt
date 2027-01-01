// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import org.json.JSONObject

/** A module of the deck's macro project, with its code. */
data class MacroModule(val name: String, val source: String)

/** A macro that can be run, by its name `Module.Name`; one that [takesShape] is given the shape pressed to start it. */
data class Macro(val name: String, val takesShape: Boolean)

/** What a notice is about: a procedure other programs run by themselves, a call that stops a run, hidden text, or
 *  a module that could not be checked. */
enum class NoticeKind(val wire: String) {
    AUTOMATIC("automatic"),
    REFUSED("refused"),
    HIDDEN_TEXT("hiddenText"),
    UNREADABLE("unreadable"),
}

/** One thing to look at in the code before running it; [name] is the procedure or the call. */
data class MacroNotice(val kind: NoticeKind, val module: String, val line: Int, val name: String)

enum class FailureKind(val wire: String) {
    PROJECT("project"),
    SYNTAX("syntax"),
    RUNTIME("runtime"),
    REFUSED("refused"),
    START("start"),
    STOPPED("stopped"),
    NO_SUCH_MACRO("noSuchMacro"),
}

/** Why a run failed, or why the project cannot be run; [message] is the engine's own words. */
data class MacroFailure(
    val kind: FailureKind,
    val module: String?,
    val line: Int?,
    val name: String?,
    val message: String,
)

/** A deck's macros. A deck with none has no [modules] and no [problem]. */
data class DeckMacros(
    val modules: List<MacroModule>,
    val macros: List<Macro>,
    val notices: List<MacroNotice>,
    /** Set when the project cannot be read as VBA, so nothing in it runs. */
    val problem: MacroFailure?,
) {
    val present: Boolean get() = modules.isNotEmpty() || problem != null

    /** Whether [name] is `Module.Control_Click` of a module here: a control's handler, which [macros] leaves out. */
    fun isClickHandler(name: String): Boolean =
        name.endsWith(CLICK_HANDLER, ignoreCase = true) &&
            modules.any { it.name.equals(name.substringBefore('.', ""), ignoreCase = true) }

    /** The macro [name] means: `Module.Name` or `Name`, matched without regard to case. */
    fun named(name: String): Macro? =
        macros.firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?: macros.firstOrNull { it.name.substringAfter('.').equals(name, ignoreCase = true) }
}

private const val CLICK_HANDLER = "_Click"

/** The shape whose press starts a macro. */
data class MacroShape(val slide: Int, val shape: Int)

/** How a run ended: [error] where it failed, [kept] whether what it changed stayed, and how the deck now stands. */
data class MacroRun(val error: MacroFailure?, val kept: Boolean, val changes: Changes)

/** What a running macro asks of the app, or tells it. */
sealed interface MacroEvent {
    /** `MsgBox`: [buttons] is its value of the `vb` constants. */
    data class Message(val prompt: String, val buttons: Int, val title: String) : MacroEvent

    data class Input(val prompt: String, val title: String, val default: String) : MacroEvent

    /** The macro failed after changing the deck: whether to keep what it did. */
    data class Keep(val error: MacroFailure) : MacroEvent

    data class Changed(val changes: Changes) : MacroEvent

    /** The macro moved the slide show. */
    data class Show(val standing: ShowStanding) : MacroEvent

    /** A line of `Debug.Print`. */
    data class Print(val line: String) : MacroEvent
}

/** The answer to a [MacroEvent] that asks. */
sealed interface MacroAnswer {
    /** The `vb` value of the button pressed. */
    data class Button(val value: Int) : MacroAnswer

    /** What was typed; empty where cancelled. */
    data class Text(val text: String) : MacroAnswer

    data class Keep(val keep: Boolean) : MacroAnswer
}

/**
 * The app's side of a running macro, called on the thread that asked for the run. A box it answers with null is one
 * left unanswered, which stops the macro.
 */
fun interface MacroScreen {
    fun take(event: MacroEvent): MacroAnswer?
}

/** The engine's side of [MacroScreen]: one JSON object in, the answer's JSON or null out. */
internal class MacroExchange(private val screen: MacroScreen) {
    /** Called by the engine by its name, so the shrinker keeps it (proguard-rules.pro). */
    fun exchange(event: String): String? {
        val read = MacroWire.event(JSONObject(event))
        return screen.take(read)?.let(MacroWire::answer)?.toString()
    }
}

/** The macro requests and answers as JSON. */
internal object MacroWire {

    fun macros(answer: JSONObject): DeckMacros {
        val modules = answer.getJSONArray("modules")
        val macros = answer.getJSONArray("macros")
        val notices = answer.getJSONArray("notices")
        return DeckMacros(
            modules = List(modules.length()) {
                val module = modules.getJSONObject(it)
                MacroModule(module.getString("name"), module.getString("source"))
            },
            macros = List(macros.length()) {
                val macro = macros.getJSONObject(it)
                Macro(macro.getString("name"), macro.getBoolean("takesShape"))
            },
            notices = List(notices.length()) {
                val notice = notices.getJSONObject(it)
                val kind = notice.getString("kind")
                MacroNotice(
                    NoticeKind.entries.firstOrNull { k -> k.wire == kind } ?: NoticeKind.UNREADABLE,
                    notice.getString("module"),
                    notice.getInt("line"),
                    notice.getString("name"),
                )
            },
            problem = answer.optJSONObject("problem")?.let(::failure),
        )
    }

    fun failure(value: JSONObject): MacroFailure {
        val kind = value.getString("kind")
        return MacroFailure(
            kind = FailureKind.entries.firstOrNull { it.wire == kind } ?: FailureKind.RUNTIME,
            module = if (value.isNull("module")) null else value.getString("module"),
            line = if (value.isNull("line")) null else value.getInt("line"),
            name = if (value.isNull("name")) null else value.getString("name"),
            message = value.getString("message"),
        )
    }

    fun run(answer: JSONObject) = MacroRun(
        error = answer.optJSONObject("error")?.let(::failure),
        kept = answer.getBoolean("kept"),
        changes = SlidesWire.changes(answer),
    )

    fun event(value: JSONObject): MacroEvent = when (val type = value.getString("type")) {
        "message" -> MacroEvent.Message(value.getString("prompt"), value.getInt("buttons"), value.getString("title"))
        "input" -> MacroEvent.Input(value.getString("prompt"), value.getString("title"), value.getString("default"))
        "keep" -> MacroEvent.Keep(failure(value.getJSONObject("error")))
        "changed" -> MacroEvent.Changed(SlidesWire.changes(value))
        "show" -> MacroEvent.Show(ShowWire.standing(value))
        "print" -> MacroEvent.Print(value.getString("line"))
        else -> throw SlidesException(EngineNames.UNREADABLE, type)
    }

    fun answer(answer: MacroAnswer): JSONObject = when (answer) {
        is MacroAnswer.Button -> JSONObject().put("button", answer.value)
        is MacroAnswer.Text -> JSONObject().put("text", answer.text)
        is MacroAnswer.Keep -> JSONObject().put("keep", answer.keep)
    }
}

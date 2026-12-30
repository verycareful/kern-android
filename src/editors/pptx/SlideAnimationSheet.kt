// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.layout.OptionRow
import dev.kern.slidesbridge.SlideEffect
import dev.kern.slidesbridge.TimingOp

/** The effects that bring an object on or take it off, under the engine's names. */
private val ENTRANCES = listOf(
    "appear", "fade", "flyIn", "floatUp", "floatDown", "wipe", "split", "circle", "wheel", "randomBars", "zoom",
    "blinds", "box", "checkerboard", "diamond", "dissolve", "plus", "strips", "wedge",
)

/** The effects Kern adds, by the kind of animation, under the engine's names. */
private val EFFECTS = mapOf(
    "entrance" to ENTRANCES,
    "emphasis" to listOf("growShrink", "spin", "transparency"),
    "exit" to ENTRANCES,
    "path" to listOf("custom"),
)

private val TRANSITIONS = listOf(
    "none", "morph", "fade", "push", "wipe", "split", "reveal", "cut", "randomBar", "circle", "diamond", "plus",
    "wheel", "cover", "pull", "zoom", "dissolve", "checker", "blinds", "comb", "strips", "wedge", "newsflash", "flash",
    "fallOver", "drape", "curtains", "wind", "prestige", "fracture", "crush", "peelOff", "pageCurlSingle",
    "pageCurlDouble", "airplane", "origami", "switch", "flip", "gallery", "prism", "doors", "window", "ferris",
    "conveyor", "pan", "glitter", "honeycomb", "ripple", "shred", "vortex", "warp", "flythrough", "random",
)

private val SECONDS = listOf(0.5, 1.0, 2.0, 3.0, 5.0)
private val DELAYS = listOf(0.0, 0.5, 1.0, 2.0)
private val STARTS = listOf("onClick", "withPrevious", "afterPrevious")

/** Straight motion paths, in slide fractions, by the string that names each. */
private val PATHS = listOf(
    R.string.slides_path_right to "M 0 0 L 0.25 0 E",
    R.string.slides_path_left to "M 0 0 L -0.25 0 E",
    R.string.slides_path_down to "M 0 0 L 0 0.25 E",
    R.string.slides_path_up to "M 0 0 L 0 -0.25 E",
)

/** The engine's `camelCase` name as words. */
internal fun timingName(name: String): String =
    name.replace(Regex("(?<=[a-z])(?=[A-Z])"), " ").lowercase().replaceFirstChar(Char::uppercase)

/** The transition and animation list of the shown slide, with a preview. */
@Composable
internal fun AnimationSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val slide = vm.slideId ?: return
    var version by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf<Int?>(null) }
    var kinds by remember { mutableStateOf(false) }
    val effects = remember(slide, version) { vm.effects(slide) }
    val transition = remember(slide, version) { vm.transition(slide) }
    val names = remember(slide, version) { vm.shapeNames(slide) }
    val editable = !vm.readOnly
    fun change(op: TimingOp) {
        vm.changeTiming(slide, op)
        version++
    }

    KernBottomSheet(onDismiss, title = stringResource(R.string.slides_animations)) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SheetActionRow(KernIcons.Play, stringResource(R.string.slides_animation_preview), {
                onDismiss()
                vm.startShow(slide)
            })

            Heading(stringResource(R.string.slides_transition))
            OptionRow(timingName(transition?.kind ?: "none"), selected = false) { if (editable) kinds = !kinds }
            if (kinds) {
                for (kind in TRANSITIONS) {
                    OptionRow(timingName(kind), selected = kind == transition?.kind) {
                        kinds = false
                        change(TimingOp.Transition(kind = kind))
                    }
                }
            }
            if (editable && transition != null && transition.plays) {
                Chips(stringResource(R.string.slides_animation_duration), SECONDS, transition.duration / 1000) {
                    change(TimingOp.Transition(duration = it * 1000))
                }
                TextButton(onClick = { change(TimingOp.ApplyToAll) }) { Text(stringResource(R.string.slides_transition_all)) }
            }

            Heading(stringResource(R.string.slides_animation_list))
            effects.forEachIndexed { number, effect ->
                val name = names[effect.shape].orEmpty()
                val what = listOfNotNull(effect.effect?.let(::timingName), timingName(effect.kind), timingName(effect.start))
                OptionRow("${number + 1}. $name · ${what.joinToString(" · ")}", selected = open == number) {
                    open = if (open == number) null else number
                }
                if (open == number && editable) {
                    if (!effect.triggered) EffectControls(number, effect, effects.lastIndex, ::change) { open = it }
                    TriggerChoices(number, effect, names, ::change) { open = null }
                }
            }

            val selected = vm.objects.selected.singleOrNull()
            if (!editable) return@Column
            Heading(stringResource(R.string.slides_animation_add))
            if (selected == null) {
                Text(
                    stringResource(R.string.slides_animation_select),
                    style = KernType.body,
                    color = KernTheme.colors.text,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
                )
            } else {
                var byParagraph by remember { mutableStateOf(false) }
                OptionRow(stringResource(R.string.slides_by_paragraph), selected = byParagraph) { byParagraph = !byParagraph }
                for ((kind, offered) in EFFECTS) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                        Text(timingName(kind), style = KernType.body, color = KernTheme.colors.text, modifier = Modifier.padding(8.dp, 12.dp))
                        for (effect in offered) {
                            TextButton(onClick = { change(TimingOp.Add(selected, kind, effect, byParagraph = byParagraph)) }) {
                                Text(timingName(effect))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EffectControls(number: Int, effect: SlideEffect, last: Int, change: (TimingOp) -> Unit, follow: (Int?) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
        TextButton(onClick = { change(TimingOp.Reorder(number, number - 1)); follow(number - 1) }, enabled = number > 0) {
            Text(stringResource(R.string.slides_animation_earlier))
        }
        TextButton(onClick = { change(TimingOp.Reorder(number, number + 1)); follow(number + 1) }, enabled = number < last) {
            Text(stringResource(R.string.slides_animation_later))
        }
        TextButton(onClick = { change(TimingOp.Remove(number)); follow(null) }) {
            Text(stringResource(R.string.slides_animation_remove))
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
        for (start in STARTS) {
            TextButton(onClick = { change(TimingOp.Start(number, start)) }) { Chosen(timingName(start), start == effect.start) }
        }
    }
    Chips(stringResource(R.string.slides_animation_duration), SECONDS, effect.duration?.div(1000)) {
        change(TimingOp.Duration(number, it * 1000))
    }
    Chips(stringResource(R.string.slides_animation_delay), DELAYS, effect.delay?.div(1000)) {
        change(TimingOp.Delay(number, it * 1000))
    }
    if (effect.kind == "path") {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            for ((label, path) in PATHS) {
                TextButton(onClick = { change(TimingOp.Path(number, path)) }) { Text(stringResource(label)) }
            }
        }
    }
}

/** Which shape's tap starts the effect, or none, to run it with the slide's other effects. */
@Composable
private fun TriggerChoices(
    number: Int,
    effect: SlideEffect,
    names: Map<Int, String>,
    change: (TimingOp) -> Unit,
    done: () -> Unit,
) {
    Heading(stringResource(R.string.slides_trigger))
    OptionRow(stringResource(R.string.slides_trigger_none), selected = !effect.triggered) {
        change(TimingOp.Trigger(number, null))
        done()
    }
    for ((shape, name) in names) {
        OptionRow(name, selected = false) {
            change(TimingOp.Trigger(number, shape))
            done()
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = KernType.body, color = KernTheme.colors.accent, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
}

@Composable
private fun Chosen(text: String, on: Boolean) {
    Text(text, color = if (on) KernTheme.colors.accent else KernTheme.colors.text)
}

/** A choice of seconds. */
@Composable
private fun Chips(label: String, offered: List<Double>, now: Double?, choose: (Double) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
        Text(label, style = KernType.body, color = KernTheme.colors.text, modifier = Modifier.padding(8.dp, 12.dp))
        for (seconds in offered) {
            TextButton(onClick = { choose(seconds) }) {
                Chosen(stringResource(R.string.slides_animation_seconds, seconds.toString()), seconds == now)
            }
        }
    }
}

/*
 * Copyright 2026 Proify, Tomakino
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.lyricon.app.activity.lyric

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.proify.lyricon.app.R
import io.github.proify.lyricon.app.bridge.AppBridge.LyricGesturePrefs
import io.github.proify.lyricon.app.compose.AppToolBarListContainer
import io.github.proify.lyricon.app.compose.IconActions
import io.github.proify.lyricon.app.compose.OpaqueDropdownPopupTheme
import io.github.proify.lyricon.app.compose.Os4DropdownPreference
import io.github.proify.lyricon.app.compose.Os4SpinnerPreference
import io.github.proify.lyricon.app.compose.preference.DoubleInputPreference
import io.github.proify.lyricon.app.compose.preference.LongInputPreference
import io.github.proify.lyricon.app.compose.preference.PreferenceValueDisplay
import io.github.proify.lyricon.app.compose.preference.RectInputPreference
import io.github.proify.lyricon.app.compose.preference.StringInputPreference
import io.github.proify.lyricon.app.compose.preference.rememberBooleanPreference
import io.github.proify.lyricon.app.compose.preference.rememberIntPreference
import io.github.proify.lyricon.app.compose.preference.rememberStringPreference
import io.github.proify.lyricon.app.util.LyricPrefs
import io.github.proify.lyricon.app.util.Utils
import io.github.proify.lyricon.app.util.editCommit
import io.github.proify.lyricon.lyric.style.BasicStyle
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.window.WindowDialog

class BasicLyricStyleActivity : AbstractLyricActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            BasicLyricSettingsScreen()
        }
    }

}

@Composable
fun BasicLyricSettingsScreen(
    title: String = stringResource(R.string.activity_basic_settings),
    canBack: Boolean = true,
    bottomBar: @Composable () -> Unit = {},
    preferences: SharedPreferences = LyricPrefs.basicStylePrefs,
) {
    val context = LocalContext.current

    AppToolBarListContainer(
        title = title,
        canBack = canBack,
        bottomBar = bottomBar
    ) {
        // Flyme / Meizu：原生状态栏 Ticker 入口置顶展示（与覆盖层互斥）
        if (Utils.isFlyme) {
            item(key = "flyme_ticker") {
                SmallTitle(
                    text = stringResource(R.string.section_flyme),
                    insideMargin = PaddingValues(
                        start = 26.dp,
                        top = 0.dp,
                        end = 26.dp,
                        bottom = 10.dp
                    )
                )
                Card(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth(),
                ) {
                    var meizuTickerEnabled by rememberBooleanPreference(
                        preferences,
                        "lyric_style_base_meizu_ticker_enabled",
                        BasicStyle.Defaults.MEIZU_TICKER_ENABLED
                    )
                    SwitchPreference(
                        checked = meizuTickerEnabled,
                        onCheckedChange = { meizuTickerEnabled = it },
                        startAction = {
                            IconActions(painterResource(R.drawable.ic_music_note))
                        },
                        title = stringResource(R.string.item_meizu_ticker_enable),
                        summary = stringResource(R.string.item_meizu_ticker_enable_summary),
                    )
                }
            }
        }

        item(key = "base") {
            SmallTitle(
                text = stringResource(R.string.section_basic),
                insideMargin = PaddingValues(
                    start = 26.dp,
                    top = 0.dp,
                    end = 26.dp,
                    bottom = 10.dp
                )
            )
            Card(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth(),
            ) {
                val anchor = rememberStringPreference(
                    preferences,
                    "lyric_style_base_anchor",
                    BasicStyle.Defaults.ANCHOR
                )

                ArrowPreference(
                    title = stringResource(R.string.item_base_anchor),
                    startAction = {
                        IconActions(painterResource(R.drawable.ic_locationon))
                    },
                    summary = anchor.value,
                    onClick = {
                        context.startActivity(
                            Intent(context, AnchorViewTreeActivity::class.java)
                        )
                    }
                )

                val insertionOrder = preferences.getInt(
                    "lyric_style_base_insertion_order",
                    BasicStyle.Defaults.INSERTION_ORDER
                )

                val selectedIndex = remember { mutableIntStateOf(0) }

                val optionKeys = listOf(
                    BasicStyle.INSERTION_ORDER_BEFORE,
                    BasicStyle.INSERTION_ORDER_AFTER
                )

                val options = listOf(
                    DropdownItem(title = stringResource(R.string.item_base_insertion_before)),
                    DropdownItem(title = stringResource(R.string.item_base_insertion_after)),
                )

                optionKeys.forEachIndexed { index, key ->
                    if (insertionOrder == key) {
                        selectedIndex.intValue = index
                    }
                }

                OpaqueDropdownPopupTheme {
                    Os4SpinnerPreference(
                        startAction = {
                            IconActions(painterResource(R.drawable.ic_stack))
                        },
                        title = stringResource(R.string.item_base_insertion_order),
                        items = options,
                        selectedIndex = selectedIndex.intValue,
                        onSelectedIndexChange = {
                            selectedIndex.intValue = it
                            preferences.editCommit {
                                putInt(
                                    "lyric_style_base_insertion_order",
                                    optionKeys[it]
                                )
                            }
                        }
                    )
                }

                val statusStrategyKeys = listOf(
                    BasicStyle.STATUS_COLOR_STRATEGY_PRECISE,
                    BasicStyle.STATUS_COLOR_STRATEGY_COMPAT
                )

                val statusStrategyOptions = listOf(
                    DropdownItem(
                        title = stringResource(R.string.option_status_color_strategy_precise)
                    ),
                    DropdownItem(
                        title = stringResource(R.string.option_status_color_strategy_compat)
                    ),
                )

                val currentStatusStrategy = preferences.getInt(
                    "lyric_style_base_status_color_strategy",
                    BasicStyle.Defaults.STATUS_COLOR_STRATEGY
                )

                val selectedStatusStrategyIndex = remember {
                    mutableIntStateOf(
                        statusStrategyKeys.indexOf(currentStatusStrategy).coerceAtLeast(0)
                    )
                }

                OpaqueDropdownPopupTheme {
                    Os4SpinnerPreference(
                        startAction = {
                            IconActions(painterResource(R.drawable.ic_palette))
                        },
                        title = stringResource(R.string.item_status_color_strategy),
                        items = statusStrategyOptions,
                        selectedIndex = selectedStatusStrategyIndex.intValue,
                        onSelectedIndexChange = {
                            selectedStatusStrategyIndex.intValue = it
                            preferences.editCommit {
                                putInt(
                                    "lyric_style_base_status_color_strategy",
                                    statusStrategyKeys[it]
                                )
                            }
                        }
                    )
                }

                RectInputPreference(
                    preferences,
                    "lyric_style_base_margins",
                    stringResource(R.string.item_base_margins),
                    dialogSummary = stringResource(R.string.dialog_summary_base_margins),
                    startAction = {
                        IconActions(painterResource(R.drawable.ic_margin))
                    },
                )

                RectInputPreference(
                    preferences,
                    "lyric_style_base_paddings",
                    stringResource(R.string.item_base_paddings),
                    dialogSummary = stringResource(R.string.dialog_summary_base_paddings),
                    startAction = {
                        IconActions(painterResource(R.drawable.ic_padding))
                    }
                )

                DoubleInputPreference(
                    preferences = preferences,
                    key = "lyric_style_base_width",
                    title = stringResource(R.string.item_base_width),
                    dialogSummary = stringResource(R.string.dialog_summary_base_width),
                    range = 0.0..8000.0,
                    startAction = {
                        IconActions(painterResource(R.drawable.ic_width_normal))
                    },
                )
                DoubleInputPreference(
                    preferences = preferences,
                    key = "lyric_style_base_width_in_landscape",
                    title = stringResource(R.string.item_base_width_in_landscape),
                    dialogSummary = stringResource(R.string.dialog_summary_base_width_in_landscape),
                    range = 0.0..8000.0,
                    startAction = {
                        IconActions(painterResource(R.drawable.ic_width_normal))
                    },
                )
                // 胶囊模式宽度：ColorOS 流体云与小米超级岛自动缩短共用
                if (Utils.isOPlus || Utils.isHyperOs3OrAbove) {
                    DoubleInputPreference(
                        preferences = preferences,
                        key = "lyric_style_base_width_in_coloros_capsule_mode",
                        title = stringResource(R.string.item_base_width_color_os_capsule),
                        dialogSummary = stringResource(R.string.dialog_summary_base_width_color_os_capsule),
                        range = 0.0..8000.0,
                        startAction = {
                            IconActions(painterResource(R.drawable.ic_width_normal))
                        },
                    )
                    DoubleInputPreference(
                        preferences = preferences,
                        key = "lyric_style_base_width_in_coloros_capsule_mode_in_landscape",
                        title = stringResource(R.string.item_base_width_color_os_capsule_in_landscape),
                        dialogSummary = stringResource(R.string.dialog_summary_base_width_color_os_capsule_in_landscape),
                        range = 0.0..8000.0,
                        startAction = {
                            IconActions(painterResource(R.drawable.ic_width_normal))
                        },
                    )
                }

                ArrowPreference(
                    startAction = {
                        IconActions(painterResource(R.drawable.ic_visibility))
                    },
                    title = stringResource(R.string.item_config_view_rules),
                    onClick = {
                        context.startActivity(
                            Intent(context, ViewRulesTreeActivity::class.java)
                        )
                    }
                )

                StringInputPreference(
                    preferences = preferences,
                    key = "lyric_style_base_blocked_words_regex",
                    title = stringResource(R.string.item_base_blocked_words_regex),
                    dialogSummary = stringResource(R.string.dialog_summary_base_blocked_words_regex),
                    startAction = {
                        IconActions(painterResource(R.drawable.ic_visibility_off))
                    }
                )

                ChineseConversionPreference(preferences)
            }
        }


        item(key = "hdr") {
            SmallTitle(
                text = stringResource(R.string.section_hdr),
                insideMargin = PaddingValues(
                    start = 26.dp,
                    top = 16.dp,
                    end = 26.dp,
                    bottom = 10.dp
                )
            )
            Card(
                modifier = Modifier
                    .padding(start = 16.dp, top = 0.dp, end = 16.dp)
                    .fillMaxWidth(),
            ) {
                var isHdrHighlightEnabled by rememberBooleanPreference(
                    preferences,
                    "lyric_style_base_hdr_highlight_enabled",
                    BasicStyle.Defaults.HDR_HIGHLIGHT_ENABLED
                )

                SwitchPreference(
                    checked = isHdrHighlightEnabled,
                    onCheckedChange = { isHdrHighlightEnabled = it },
                    startAction = {
                        IconActions(painterResource(R.drawable.lightbulb_2_24px))
                    },
                    title = stringResource(R.string.item_base_hdr_highlight),
                    summary = stringResource(R.string.item_base_hdr_highlight_summary),
                )

                DoubleInputPreference(
                    preferences = preferences,
                    key = "lyric_style_base_hdr_brightness_ratio",
                    title = stringResource(R.string.item_base_hdr_brightness_ratio),
                    defaultValue = BasicStyle.Defaults.HDR_BRIGHTNESS_RATIO.toDouble(),
                    dialogSummary = stringResource(R.string.dialog_summary_base_hdr_brightness_ratio),
                    range = 1.0..4.0,
                    enabled = isHdrHighlightEnabled,
                    startAction = {
                        IconActions(painterResource(R.drawable.ic_brightness7))
                    },
                )

            }
        }

        item(key = "visibility") {
            SmallTitle(
                text = stringResource(R.string.section_visibility),
                insideMargin = PaddingValues(
                    start = 26.dp,
                    top = 16.dp,
                    end = 26.dp,
                    bottom = 10.dp
                )
            )
            Card(
                modifier = Modifier
                    .padding(start = 16.dp, top = 0.dp, end = 16.dp)
                    .fillMaxWidth(),
            ) {

                var isHideOnLockScreenEnabled by rememberBooleanPreference(
                    preferences,
                    "lyric_style_base_hide_on_lock_screen",
                    BasicStyle.Defaults.HIDE_ON_LOCK_SCREEN
                )
                SwitchPreference(
                    checked = isHideOnLockScreenEnabled,
                    onCheckedChange = { isHideOnLockScreenEnabled = it },
                    startAction = {
                        IconActions(painterResource(R.drawable.ic_visibility_off))
                    },
                    title = stringResource(R.string.item_base_lockscreen_hidden),
                )

                HideWhenNoLyric(preferences)
                HideWhenNoUpdate(preferences)
                HideWhenKeywords(preferences)

                if (Utils.isHyperOs3OrAbove) {
                    var isXiaomiIslandTempHideEnabled by rememberBooleanPreference(
                        preferences,
                        "lyric_style_base_xiaomi_island_temp_hide_enabled",
                        BasicStyle.Defaults.XIAOMI_ISLAND_TEMP_HIDE_ENABLED
                    )
                    SwitchPreference(
                        checked = isXiaomiIslandTempHideEnabled,
                        onCheckedChange = { isXiaomiIslandTempHideEnabled = it },
                        startAction = {
                            IconActions(painterResource(R.drawable.ic_visibility_off))
                        },
                        title = stringResource(R.string.item_base_xiaomi_island_temp_hide),
                        summary = stringResource(R.string.item_base_xiaomi_island_temp_hide_summary),
                    )

                    var isXiaomiIslandAutoShrinkEnabled by rememberBooleanPreference(
                        preferences,
                        "lyric_style_base_xiaomi_island_auto_shrink_enabled",
                        BasicStyle.Defaults.XIAOMI_ISLAND_AUTO_SHRINK_ENABLED
                    )
                    SwitchPreference(
                        checked = isXiaomiIslandAutoShrinkEnabled,
                        onCheckedChange = { isXiaomiIslandAutoShrinkEnabled = it },
                        enabled = !isXiaomiIslandTempHideEnabled,
                        startAction = {
                            IconActions(painterResource(R.drawable.ic_width_normal))
                        },
                        title = stringResource(R.string.item_base_xiaomi_island_auto_shrink),
                        summary = stringResource(R.string.item_base_xiaomi_island_auto_shrink_summary),
                    )
                }
            }
        }

        item(key = "gesture") {
            SmallTitle(
                text = stringResource(R.string.section_gesture),
                insideMargin = PaddingValues(
                    start = 26.dp,
                    top = 16.dp,
                    end = 26.dp,
                    bottom = 10.dp
                )
            )
            Card(
                modifier = Modifier
                    .padding(start = 16.dp, top = 0.dp, end = 16.dp)
                    .fillMaxWidth(),
            ) {

                var gestureEnabled by rememberBooleanPreference(
                    preferences,
                    LyricGesturePrefs.KEY_ENABLED,
                    LyricGesturePrefs.DEFAULT_ENABLED
                )
                SwitchPreference(
                    checked = gestureEnabled,
                    onCheckedChange = { gestureEnabled = it },
                    startAction = {
                        IconActions(painterResource(R.drawable.ic_music_note))
                    },
                    title = stringResource(R.string.item_gesture_enable),
                    summary = stringResource(R.string.item_gesture_summary),
                )

                // 根窗口触摸拦截：手势失效（尤其流体云胶囊显示时）的兜底开关，
                // 关闭后歌词手势退回系统正常派发路径，无需卸载模块。
                var rootTouchHookEnabled by rememberBooleanPreference(
                    preferences,
                    LyricGesturePrefs.KEY_ROOT_TOUCH_HOOK,
                    LyricGesturePrefs.DEFAULT_ROOT_TOUCH_HOOK
                )
                SwitchPreference(
                    checked = rootTouchHookEnabled,
                    onCheckedChange = { rootTouchHookEnabled = it },
                    startAction = {
                        IconActions(painterResource(R.drawable.ic_gesture_tap))
                    },
                    title = stringResource(R.string.item_gesture_root_touch_hook),
                    summary = stringResource(R.string.item_gesture_root_touch_hook_summary),
                )

                var gestureHapticEnabled by rememberBooleanPreference(
                    preferences,
                    LyricGesturePrefs.KEY_HAPTIC,
                    LyricGesturePrefs.DEFAULT_HAPTIC
                )
                SwitchPreference(
                    checked = gestureHapticEnabled,
                    onCheckedChange = { gestureHapticEnabled = it },
                    startAction = {
                        IconActions(painterResource(R.drawable.mobile_vibrate_fill1_24px))
                    },
                    title = stringResource(R.string.item_gesture_haptic),
                    summary = stringResource(R.string.item_gesture_haptic_summary),
                )

                val (swipeLeft, setSwipeLeft) = rememberIntPreference(
                    preferences, LyricGesturePrefs.KEY_SWIPE_LEFT, LyricGesturePrefs.DEFAULT_SWIPE_LEFT
                )
                val (swipeRight, setSwipeRight) = rememberIntPreference(
                    preferences, LyricGesturePrefs.KEY_SWIPE_RIGHT, LyricGesturePrefs.DEFAULT_SWIPE_RIGHT
                )
                val (tap, setTap) = rememberIntPreference(
                    preferences, LyricGesturePrefs.KEY_TAP, LyricGesturePrefs.DEFAULT_TAP
                )
                val (longPress, setLongPress) = rememberIntPreference(
                    preferences, LyricGesturePrefs.KEY_LONG_PRESS, LyricGesturePrefs.DEFAULT_LONG_PRESS
                )
                GestureActionSpinner(
                    swipeLeft, setSwipeLeft,
                    title = stringResource(R.string.item_gesture_swipe_left),
                    iconRes = R.drawable.ic_gesture_swipe_left
                )
                GestureActionSpinner(
                    swipeRight, setSwipeRight,
                    title = stringResource(R.string.item_gesture_swipe_right),
                    iconRes = R.drawable.ic_gesture_swipe_right
                )
                GestureActionSpinner(
                    tap, setTap,
                    title = stringResource(R.string.item_gesture_tap),
                    iconRes = R.drawable.ic_gesture_tap
                )
                GestureActionSpinner(
                    longPress, setLongPress,
                    title = stringResource(R.string.item_gesture_long_press),
                    iconRes = R.drawable.ic_gesture_long_press
                )
                val actions = listOf(swipeLeft, swipeRight, tap, longPress)
                if (gestureEnabled && LyricGesturePrefs.ACTION_TOGGLE_CLOCK in actions) {
                    ClockRestorePreference(preferences)
                }

                SeekBarStyleSpinner(preferences)
            }
        }

        item("bottom_spacer") {
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * 手势动作选择器：一个手势对应一个 [Os4SpinnerPreference]，
 * 可选项为 [LyricGesturePrefs.ACTION_NONE] 等动作常量
 */
@Composable
private fun GestureActionSpinner(
    action: Int,
    onActionChange: (Int) -> Unit,
    title: String,
    iconRes: Int
) {
    val optionActions = listOf(
        LyricGesturePrefs.ACTION_NONE,
        LyricGesturePrefs.ACTION_TOGGLE_PLAY,
        LyricGesturePrefs.ACTION_PREVIOUS,
        LyricGesturePrefs.ACTION_NEXT,
        LyricGesturePrefs.ACTION_OPEN_CONTROL,
        LyricGesturePrefs.ACTION_TOGGLE_CLOCK,
        LyricGesturePrefs.ACTION_EXPAND_CAPSULE
    )

    val optionItems = listOf(
        DropdownItem(title = stringResource(R.string.option_gesture_none)),
        DropdownItem(title = stringResource(R.string.option_gesture_toggle_play)),
        DropdownItem(title = stringResource(R.string.option_gesture_previous)),
        DropdownItem(title = stringResource(R.string.option_gesture_next)),
        DropdownItem(title = stringResource(R.string.option_gesture_open_control)),
        DropdownItem(title = stringResource(R.string.option_gesture_toggle_clock)),
        DropdownItem(title = stringResource(R.string.option_gesture_expand_capsule)),
    )

    OpaqueDropdownPopupTheme {
        Os4SpinnerPreference(
            startAction = {
                IconActions(painterResource(iconRes))
            },
            title = title,
            items = optionItems,
            selectedIndex = optionActions.indexOf(action).coerceAtLeast(0),
            onSelectedIndexChange = { onActionChange(optionActions[it]) }
        )
    }
}

@Composable
private fun ClockRestorePreference(preferences: SharedPreferences) {
    val manual = LyricGesturePrefs.DEFAULT_CLOCK_RESTORE_SECONDS
    val range = LyricGesturePrefs.CLOCK_RESTORE_SECONDS_RANGE
    var seconds by rememberIntPreference(preferences, LyricGesturePrefs.KEY_CLOCK_RESTORE_SECONDS, manual)
    val current = seconds.takeIf { it in range } ?: manual
    val presets = listOf(manual, 2, 5)
    val presetIndex = presets.indexOf(current)
    val customLabel = if (presetIndex < 0) {
        stringResource(R.string.option_clock_restore_custom_seconds, current)
    } else {
        stringResource(R.string.option_clock_restore_custom)
    }
    val title = stringResource(R.string.item_clock_restore)
    var draft by rememberSaveable { mutableStateOf<String?>(null) }

    OpaqueDropdownPopupTheme {
        Os4DropdownPreference(
            title = title,
            startAction = { IconActions(painterResource(R.drawable.update_24px)) },
            items = presets.map { value ->
                if (value == manual) stringResource(R.string.option_clock_restore_manual)
                else stringResource(R.string.option_clock_restore_seconds, value)
            } + customLabel,
            selectedIndex = if (presetIndex < 0) presets.size else presetIndex,
            onSelectedIndexChange = { index ->
                if (index == presets.size) {
                    draft = current.takeIf { it in range }?.toString().orEmpty()
                } else {
                    seconds = presets[index]
                }
            }
        )
    }

    draft?.let { input ->
        val validSeconds = input.takeIf { it.all(Char::isDigit) }?.toIntOrNull()?.takeIf { it in range }
        WindowDialog(
            title = title,
            summary = stringResource(R.string.hint_clock_restore_seconds, range.first, range.last),
            show = true,
            onDismissRequest = { draft = null }
        ) {
            Column(modifier = Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                TextField(
                    value = input,
                    onValueChange = { draft = it },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    TextButton(
                        text = stringResource(R.string.cancel),
                        onClick = { draft = null },
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        text = stringResource(R.string.action_save),
                        enabled = validSeconds != null,
                        onClick = {
                            if (validSeconds != null) {
                                seconds = validSeconds
                                draft = null
                            }
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                }
            }
        }
    }
}

@Composable
private fun HideWhenNoLyric(preferences: SharedPreferences) {
    val hideWhenNoLyricAfterSeconds = rememberStringPreference(
        preferences,
        "lyric_style_base_no_lyric_hide_timeout",
        BasicStyle.Defaults.NO_LYRIC_HIDE_TIMEOUT.toString()
    )
    val hideWhenNoLyricAfterSecondsInt = remember(hideWhenNoLyricAfterSeconds.value) {
        hideWhenNoLyricAfterSeconds.value?.toLongOrNull()
            ?: BasicStyle.Defaults.NO_LYRIC_HIDE_TIMEOUT.toLong()
    }
    val hideWhenNoLyricSummary = remember(hideWhenNoLyricAfterSecondsInt) {
        hideWhenNoLyricAfterSecondsInt
    }.let { seconds ->
        if (seconds <= 0) {
            stringResource(R.string.option_timeout_hide_never)
        } else null
    }

    LongInputPreference(
        preferences = preferences,
        key = "lyric_style_base_no_lyric_hide_timeout",
        title = stringResource(R.string.item_base_timeout_no_lyric),
        dialogSummary = stringResource(R.string.dialog_summary_base_timeout_no_lyric),
        range = 0L..3_600_000L,
        summary = { hideWhenNoLyricSummary },
        startAction = { IconActions(painterResource(R.drawable.update_24px)) },
        display = PreferenceValueDisplay.Time(multiplier = 1000)
    )
}

@Composable
private fun HideWhenNoUpdate(preferences: SharedPreferences) {
    val seconds = rememberStringPreference(
        preferences,
        "lyric_style_base_no_update_hide_timeout",
        BasicStyle.Defaults.NO_UPDATE_HIDE_TIMEOUT.toString()
    )
    val secondsInt = remember(seconds.value) {
        seconds.value?.toLong()
            ?: BasicStyle.Defaults.NO_UPDATE_HIDE_TIMEOUT.toLong()
    }
    val summary = remember(secondsInt) {
        secondsInt
    }.let { seconds ->
        if (seconds <= 0) {
            stringResource(R.string.option_timeout_hide_never)
        } else null
    }

    LongInputPreference(
        preferences = preferences,
        key = "lyric_style_base_no_update_hide_timeout",
        title = stringResource(R.string.item_base_timeout_no_update),
        dialogSummary = stringResource(R.string.dialog_summary_base_timeout_no_update),
        range = 0L..3_600_000L,
        summary = { summary },
        startAction = { IconActions(painterResource(R.drawable.update_24px)) },
        display = PreferenceValueDisplay.Time(multiplier = 1000)
    )
}

@Composable
private fun HideWhenKeywords(preferences: SharedPreferences) {
    @Composable
    fun SecondsInput() {

        val seconds = rememberStringPreference(
            preferences,
            "lyric_style_base_keyword_hide_timeout",
            BasicStyle.Defaults.NO_UPDATE_HIDE_TIMEOUT.toString()
        )
        val secondsInt = remember(seconds.value) {
            seconds.value?.toLong()
                ?: BasicStyle.Defaults.KEYWORD_HIDE_TIMEOUT.toLong()
        }
        val summary = remember(secondsInt) {
            secondsInt
        }.let { seconds ->
            if (seconds <= 0) {
                stringResource(R.string.option_timeout_hide_never)
            } else null
        }

        LongInputPreference(
            preferences = preferences,
            key = "lyric_style_base_keyword_hide_timeout",
            title = stringResource(R.string.item_base_timeout_keyword_match),
            dialogSummary = stringResource(R.string.dialog_summary_base_timeout_keyword_match),
            range = 0L..3_600_000L,
            summary = { summary },
            startAction = { IconActions(painterResource(R.drawable.update_24px)) },
            display = PreferenceValueDisplay.Time(multiplier = 1000)
        )
    }

    @Composable
    fun RegexInput() {
        val keywords by rememberStringPreference(
            preferences,
            "lyric_style_base_timeout_hide_keywords",
            if (BasicStyle.Defaults.KEYWORD_HIDE_MATCH.isEmpty()) null
            else BasicStyle.Defaults.KEYWORD_HIDE_MATCH.joinToString()
        )
        val summary = keywords

        StringInputPreference(
            preferences = preferences,
            key = "lyric_style_base_timeout_hide_keywords",
            title = stringResource(R.string.item_base_filter_keyword_list),
            summary = summary,
            dialogSummary = stringResource(R.string.dialog_summary_base_filter_keyword_list),
            startAction = { IconActions(painterResource(R.drawable.regular_expression_24px)) },
            label = stringResource(R.string.hint_filter_keyword_input)
        )
    }

    SecondsInput()
    RegexInput()
}

@Suppress("unused")
@Composable
private fun ChineseConversionPreference(preferences: SharedPreferences) {
    // 读取当前保存的模式，默认为 OFF (0)
    val currentMode = preferences.getInt(
        "lyric_style_base_chinese_conversion_mode",
        BasicStyle.Defaults.CHINESE_CONVERSION_MODE
    )

    // 定义常量与 UI 索引的映射关系
    val modeOptions = listOf(
        BasicStyle.CHINESE_CONVERSION_OFF,
        BasicStyle.CHINESE_CONVERSION_SIMPLIFIED,
        BasicStyle.CHINESE_CONVERSION_TRADITIONAL
    )

    val selectedIndex = remember(currentMode) {
        val index = modeOptions.indexOf(currentMode)
        mutableIntStateOf(if (index != -1) index else 0)
    }

    val entries = listOf(
        DropdownItem(title = stringResource(R.string.item_base_chinese_conv_off)),
        DropdownItem(title = stringResource(R.string.item_base_chinese_conv_simplified)),
        DropdownItem(title = stringResource(R.string.item_base_chinese_conv_traditional)),
    )

    OpaqueDropdownPopupTheme {
        Os4SpinnerPreference(
            startAction = {
                IconActions(painterResource(R.drawable.translate_24px))
            },
            title = stringResource(R.string.item_base_chinese_conversion),
            items = entries,
            selectedIndex = selectedIndex.intValue,
            onSelectedIndexChange = { index ->
                selectedIndex.intValue = index
                preferences.editCommit {
                    putInt("lyric_style_base_chinese_conversion_mode", modeOptions[index])
                }
            }
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ContentPreview() {
    BasicLyricSettingsScreen()
}

/** 控制面板进度条样式选择：辉光（默认）/ ColorOS 流光，下次打开面板即生效。 */
@Composable
private fun SeekBarStyleSpinner(preferences: SharedPreferences) {
    val styles = listOf(
        LyricGesturePrefs.SEEK_BAR_STYLE_GLOW,
        LyricGesturePrefs.SEEK_BAR_STYLE_COLOROS_FLOW
    )
    val items = listOf(
        DropdownItem(title = stringResource(R.string.option_seekbar_style_glow)),
        DropdownItem(title = stringResource(R.string.option_seekbar_style_coloros_flow)),
    )
    val current = preferences.getInt(
        LyricGesturePrefs.KEY_SEEK_BAR_STYLE,
        LyricGesturePrefs.DEFAULT_SEEK_BAR_STYLE
    )
    val selectedIndex = remember(current) {
        mutableIntStateOf(styles.indexOf(current).coerceAtLeast(0))
    }
    OpaqueDropdownPopupTheme {
        Os4SpinnerPreference(
            startAction = { IconActions(painterResource(R.drawable.ic_gesture_tap)) },
            title = stringResource(R.string.item_control_seekbar_style),
            items = items,
            selectedIndex = selectedIndex.intValue,
            onSelectedIndexChange = {
                selectedIndex.intValue = it
                preferences.editCommit {
                    putInt(LyricGesturePrefs.KEY_SEEK_BAR_STYLE, styles[it])
                }
            }
        )
    }
}

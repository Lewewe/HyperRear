// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 Lewewe (HyperRear, https://github.com/Lewewe/HyperRear)
package com.os4.rear

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import java.util.Locale

/**
 * HyperRear's settings page as data, for HMC-E's Extensions page to draw (Bridge's `schema`).
 * `groups`: a list of {`title`?, `tab`? (groups with the same label share a tab in HMC-E), `items`}. An item: `type` ("switch" or "time"), `key` (its value
 * is in `query`'s state), `title`, `summary`, and optionally `requires` (a switch key that must
 * be on), `locked` (always grey), `restartHost` (HMC-E restarts the rear launcher after a change),
 * for "time" `min`, `max` (seconds; 0 is always allowed, meaning never) and `warning` (shown at 0).
 * Top level `supported`: whether this phone has the rear screen HyperRear is made for.
 * Strings come in [localeTag], HMC-E's own language.
 */
internal object Schema {
    /** The rear screen HyperRear is made for: the Xiaomi 17 Pro, 17 Pro Max, 18 Pro and 18 Pro Max. */
    private val DEVICES = setOf("pandora", "popsicle", "hongkong", "madrid")

    fun build(context: Context, localeTag: String?): Bundle {
        val c = localeTag?.let { tag ->
            context.createConfigurationContext(Configuration(context.resources.configuration)
                .apply { setLocale(Locale.forLanguageTag(tag)) })
        } ?: context
        val supported = Build.DEVICE in DEVICES
        fun item(type: String, key: String, title: Int, summary: Int, extra: Bundle.() -> Unit = {}) =
            Bundle().apply {
                putString("type", type)
                putString("key", key)
                putString("title", c.getString(title))
                putString("summary", c.getString(summary))
                // Anywhere else every switch stays grey, the first one saying why.
                if (!supported) putBoolean("locked", true)
                if (key != RearSettings.ENABLED) putString("requires", RearSettings.ENABLED)
                extra()
            }
        fun group(tab: Int?, vararg items: Bundle) = Bundle().apply {
            tab?.let { putString("tab", c.getString(it)) }
            putParcelableArrayList("items", arrayListOf(*items))
        }
        val groups = arrayListOf(
            group(null, item("switch", RearSettings.ENABLED, R.string.player,
                if (supported) R.string.player_summary else R.string.unsupported) {
                // The card is built once; a new one shows the change now.
                putBoolean("restartHost", true)
            }),
            group(R.string.tab_lyrics, item("switch", RearSettings.XIAOMI_LYRICS, R.string.xiaomi_lyrics, R.string.xiaomi_lyrics_summary)),
            group(R.string.tab_lyrics,
                item("slider", RearSettings.LYRICS_SIZE, R.string.lyrics_size, R.string.lyrics_size_summary) {
                    putInt("min", 50)
                    putInt("max", 200)
                    putInt("detent", RearSettings.LYRICS_SIZE_DEFAULT)
                    putString("unit", "%")
                },
                item("switch", RearSettings.PROGRESS_RING, R.string.progress_ring, R.string.progress_ring_summary)),
            group(R.string.tab_look,
                item("switch", RearSettings.GRADIENT_BACKGROUND, R.string.gradient_background, R.string.gradient_background_summary),
                item("choice", RearSettings.GRADIENT_STYLE, R.string.gradient_style, R.string.gradient_style_summary) {
                    putStringArray("requires", arrayOf(RearSettings.ENABLED, RearSettings.GRADIENT_BACKGROUND))
                    putStringArrayList("choices", arrayListOf(c.getString(R.string.gradient_regions), c.getString(R.string.gradient_mesh)))
                }),
            group(R.string.tab_look, item("switch", RearSettings.VOLUME_RING, R.string.volume, R.string.volume_summary)),
            group(R.string.tab_rest,
                item("time", RearSettings.REST_SECONDS, R.string.rest, R.string.rest_summary) {
                    putInt("min", 10)
                    putInt("max", 3600)
                    putString("warning", c.getString(R.string.rest_never_warning))
                },
                item("switch", RearSettings.REST_OLED, R.string.rest_oled, R.string.rest_oled_summary)),
        )
        return Bundle().apply {
            // HMC-E trusts this over its own device list once HyperRear is installed.
            putBoolean("supported", supported)
            putParcelableArrayList("groups", groups)
        }
    }
}

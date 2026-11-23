package io.github.offlineglass.hook.adapters.bilibili

import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Properties

internal object BilibiliGarbColors {
    private val keys = setOf("color", "color_mode", "color_second_page", "tail_color",
        "tail_color_selected", "pub_btn_plus_color", "pub_btn_shade_color_top",
        "pub_btn_shade_color_bottom", "tail_icon_ani", "tail_icon_ani_mode", "tail_icon_mode",
        "tail_icon_color", "tail_icon_color_dark", "tail_icon_color_selected",
        "tail_icon_color_selected_dark")

    fun read(source: (String) -> String?): Map<String, String> = keys.mapNotNull { key ->
        source(key)?.takeIf { it.isNotBlank() && it.length <= 24 }?.let { key to it }
    }.toMap()

    fun read(json: JSONObject): Map<String, String> = read { json.optString(it) }

    fun encode(colors: Map<String, String>): ByteArray = ByteArrayOutputStream().also { output ->
        Properties().apply { colors.forEach { (key, value) -> setProperty(key, value) } }.store(output, null)
    }.toByteArray()

    fun decode(bytes: ByteArray): Map<String, String> =
        runCatching {
            val properties = Properties().apply { load(ByteArrayInputStream(bytes)) }
            read { properties.getProperty(it) }
        }.getOrDefault(emptyMap())
}

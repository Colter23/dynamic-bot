package top.colter.dynamic.plugin

import top.colter.dynamic.core.plugin.CORE_PLUGIN_API_VERSION

// API 6 adds the quoted-message contract without breaking plugins compiled against API 5.
internal val supportedPluginApiMajors: List<Int> = listOf(CORE_PLUGIN_API_VERSION.substringBefore('.').toInt(), 5)

internal fun String.hasCompatiblePluginApi(): Boolean = trim().substringBefore('.').toIntOrNull() in supportedPluginApiMajors

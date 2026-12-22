package top.colter.dynamic.plugin

import top.colter.dynamic.core.plugin.CORE_PLUGIN_API_VERSION

// API 7 新增消息格式接口。旧插件仍可使用 API 6 的引用消息和 API 5 的普通消息。
internal val supportedPluginApiMajors: List<Int> = listOf(CORE_PLUGIN_API_VERSION.substringBefore('.').toInt(), 6, 5)

internal fun String.hasCompatiblePluginApi(): Boolean = trim().substringBefore('.').toIntOrNull() in supportedPluginApiMajors

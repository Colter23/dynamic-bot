package top.colter.dynamic.plugin

import top.colter.dynamic.core.plugin.CORE_PLUGIN_API_VERSION

// API 8 新增来源模板声明。兼容旧插件的消息格式、引用和普通消息接口。
internal val supportedPluginApiMajors: List<Int> = listOf(CORE_PLUGIN_API_VERSION.substringBefore('.').toInt(), 7, 6, 5)

internal fun String.hasCompatiblePluginApi(): Boolean = trim().substringBefore('.').toIntOrNull() in supportedPluginApiMajors

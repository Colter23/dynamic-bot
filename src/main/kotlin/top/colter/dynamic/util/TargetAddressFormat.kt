package top.colter.dynamic.util

import top.colter.dynamic.core.data.TargetAddress

internal fun TargetAddress.displayValue(): String {
    val platform = platformId.value
    val kindName = kind.name
    val external = externalId.trim()
    val scope = scopeId?.trim().orEmpty()
    val thread = threadId?.trim().orEmpty()
    return when {
        scope.isEmpty() && thread.isEmpty() -> "$platform:$kindName:$external"
        thread.isEmpty() -> "$platform:$kindName:$external:$scope"
        else -> "$platform:$kindName:$external:$scope:$thread"
    }
}

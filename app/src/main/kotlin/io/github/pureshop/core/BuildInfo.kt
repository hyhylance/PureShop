package io.github.pureshop.core

import io.github.pureshop.BuildConfig

object BuildInfo {
    @JvmField
    val VERSION_NAME: String = BuildConfig.VERSION_NAME

    @JvmField
    val VERSION_CODE: Int = BuildConfig.VERSION_CODE

    @JvmField
    val BUILD_STAMP: String = BuildConfig.BUILD_STAMP
}

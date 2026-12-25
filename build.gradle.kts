plugins {
    id("com.android.application") version "9.3.1" apply false
    // AGP 9 起内置 Kotlin 支持，不再需要 org.jetbrains.kotlin.android 插件
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.20" apply false
}

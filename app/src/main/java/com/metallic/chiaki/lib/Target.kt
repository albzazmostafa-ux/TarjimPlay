package com.metallic.chiaki.lib

/** Console type. Numeric values verified from the app's enum constants. */
enum class Target(val value: Int) {
    PS4_UNKNOWN(0),
    PS4_8(800),
    PS4_9(900),
    PS4_10(1000),
    PS5_UNKNOWN(1000000),
    PS5_1(1000100);

    val isPS5: Boolean get() = this == PS5_UNKNOWN || this == PS5_1

    companion object {
        /** Called from native code. */
        @JvmStatic
        fun fromValue(value: Int): Target = entries.firstOrNull { it.value == value } ?: PS4_UNKNOWN
    }
}

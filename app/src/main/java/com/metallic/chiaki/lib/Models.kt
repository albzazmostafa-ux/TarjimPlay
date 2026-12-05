package com.metallic.chiaki.lib

/** Video codec. Values verified from the app's enum constants (H264=0, H265=1, H265_HDR=2). */
enum class Codec(val value: Int) {
    CODEC_H264(0),
    CODEC_H265(1),
    CODEC_H265_HDR(2),
}

class ErrorCode(val value: Int) {
    val isSuccess: Boolean get() = value == 0
    override fun toString(): String = "ErrorCode($value)"
}

class QuitReason(val value: Int) {
    val isError: Boolean get() = ChiakiNative.quitReasonIsError(value)
    override fun toString(): String = ChiakiNative.quitReasonToString(value)
}

/** Constructor order verified from the app's toString(): width, height, maxFPS, bitrate, codec. */
class ConnectVideoProfile(
    val width: Int,
    val height: Int,
    val maxFPS: Int,
    val bitrate: Int,
    val codec: Codec,
)

/** Field order verified from the app's toString(): ps5, host, registKey, morning, videoProfile. */
class ConnectInfo(
    val ps5: Boolean,
    val host: String,
    val registKey: ByteArray,
    val morning: ByteArray,
    val videoProfile: ConnectVideoProfile,
)

class ControllerTouch(
    var x: Short,
    var y: Short,
    var id: Byte,
)

/**
 * Controller input sent to the native session. Field names and types are read by the native code,
 * so keep them exactly as declared here.
 */
class ControllerState(
    var buttons: Int = 0,
    var l2State: Byte = 0,
    var r2State: Byte = 0,
    var leftX: Short = 0,
    var leftY: Short = 0,
    var rightX: Short = 0,
    var rightY: Short = 0,
    var touchIdNext: Byte = 0,
    var touches: Array<ControllerTouch> = Array(MAX_TOUCHES) { ControllerTouch(0, 0, -1) },
    var accelX: Float = 0f,
    var accelY: Float = 0f,
    var accelZ: Float = 0f,
    var gyroX: Float = 0f,
    var gyroY: Float = 0f,
    var gyroZ: Float = 0f,
    var orientW: Float = 0f,
    var orientX: Float = 0f,
    var orientY: Float = 0f,
    var orientZ: Float = 0f,
) {
    companion object {
        const val MAX_TOUCHES = 2

        // Bit positions verified from the app's ControllerState constants.
        const val BUTTON_CROSS = 1 shl 0
        const val BUTTON_MOON = 1 shl 1
        const val BUTTON_BOX = 1 shl 2
        const val BUTTON_PYRAMID = 1 shl 3
        const val BUTTON_DPAD_LEFT = 1 shl 4
        const val BUTTON_DPAD_RIGHT = 1 shl 5
        const val BUTTON_DPAD_UP = 1 shl 6
        const val BUTTON_DPAD_DOWN = 1 shl 7
        const val BUTTON_L1 = 1 shl 8
        const val BUTTON_R1 = 1 shl 9
        const val BUTTON_L3 = 1 shl 10
        const val BUTTON_R3 = 1 shl 11
        const val BUTTON_OPTIONS = 1 shl 12
        const val BUTTON_SHARE = 1 shl 13
        const val BUTTON_TOUCHPAD = 1 shl 14
        const val BUTTON_PS = 1 shl 15
    }
}

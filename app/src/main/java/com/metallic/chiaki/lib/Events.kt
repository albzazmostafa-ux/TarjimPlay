package com.metallic.chiaki.lib

/** Events delivered from the native session. Class names match the app's Java API. */
sealed class Event

object ConnectedEvent : Event()

class LoginPinRequestEvent(val pinIncorrect: Boolean) : Event()

class QuitEvent(val reason: QuitReason, val reasonString: String?) : Event()

class RumbleEvent(val left: Byte, val right: Byte) : Event()

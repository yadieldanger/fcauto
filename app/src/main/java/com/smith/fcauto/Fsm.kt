package com.smith.fcauto

object Fsm {
    @Volatile var autoEnabled = false
    @Volatile var screen = "unknown"    // "lobby" | "match" | "paused" | "unknown"
    @Volatile var status = "idle"
    @Volatile var fps = 0f
}

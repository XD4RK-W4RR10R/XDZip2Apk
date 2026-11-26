package com.example.domain

enum class FloatingTool(val label: String) {
    NOTES("Notes"),
    CALCULATOR("Calc"),
    TIMER("Timer"),
    CLIPS("Clips")
}

enum class WindowSnapTarget(val label: String) {
    TOP("Snap Top"),
    BOTTOM("Snap Bottom"),
    LEFT("Snap Left"),
    RIGHT("Snap Right")
}

enum class BubbleSize(val label: String, val sizeDp: Int) {
    COMPACT("Compact", 46),
    STANDARD("Standard", 54),
    LARGE("Large", 64)
}

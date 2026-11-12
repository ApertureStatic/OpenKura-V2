package dev.dyzjct.kura.util.interfaces

interface DisplayEnum {
    val displayName: CharSequence
    val displayString: String get() = displayName.toString()
}

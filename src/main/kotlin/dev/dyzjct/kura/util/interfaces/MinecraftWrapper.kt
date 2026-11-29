package dev.dyzjct.kura.util.interfaces

import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientPacketListener
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.multiplayer.MultiPlayerGameMode
import net.minecraft.client.multiplayer.ClientLevel

val Minecraft.tickDelta: Float
    get() = this.deltaTracker?.getGameTimeDeltaPartialTick(true) ?: 1.0f

interface MinecraftWrapper {
    val mc: Minecraft get() = Minecraft.getInstance()
    val minecraft: Minecraft get() = mc
    val player: LocalPlayer? get() = mc.player
    val world: ClientLevel? get() = mc.level
    val playerController: MultiPlayerGameMode? get() = mc.gameMode
    val connection: ClientPacketListener? get() = mc.connection

    companion object : MinecraftWrapper
}

object Wrapper {
    @JvmStatic
    val mc: Minecraft get() = Minecraft.getInstance()

    @JvmStatic
    val minecraft: Minecraft get() = mc

    @JvmStatic
    val player: LocalPlayer? get() = mc.player

    @JvmStatic
    val world: ClientLevel? get() = mc.level

    @JvmStatic
    val playerController: MultiPlayerGameMode? get() = mc.gameMode

    @JvmStatic
    val connection: ClientPacketListener? get() = mc.connection
}

typealias Helper = MinecraftWrapper

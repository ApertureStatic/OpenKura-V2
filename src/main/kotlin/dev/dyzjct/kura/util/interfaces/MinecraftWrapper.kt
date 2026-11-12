package dev.dyzjct.kura.util.interfaces

import net.minecraft.client.MinecraftClient
import net.minecraft.client.network.ClientPlayNetworkHandler
import net.minecraft.client.network.ClientPlayerEntity
import net.minecraft.client.network.ClientPlayerInteractionManager
import net.minecraft.client.world.ClientWorld

val MinecraftClient.tickDelta: Float
    get() = this.renderTickCounter?.getTickDelta(true) ?: 1.0f

interface MinecraftWrapper {
    val mc: MinecraftClient get() = MinecraftClient.getInstance()
    val minecraft: MinecraftClient get() = mc
    val player: ClientPlayerEntity? get() = mc.player
    val world: ClientWorld? get() = mc.world
    val playerController: ClientPlayerInteractionManager? get() = mc.interactionManager
    val connection: ClientPlayNetworkHandler? get() = mc.networkHandler

    companion object : MinecraftWrapper
}

object Wrapper {
    @JvmStatic
    val mc: MinecraftClient get() = MinecraftClient.getInstance()

    @JvmStatic
    val minecraft: MinecraftClient get() = mc

    @JvmStatic
    val player: ClientPlayerEntity? get() = mc.player

    @JvmStatic
    val world: ClientWorld? get() = mc.world

    @JvmStatic
    val playerController: ClientPlayerInteractionManager? get() = mc.interactionManager

    @JvmStatic
    val connection: ClientPlayNetworkHandler? get() = mc.networkHandler
}

typealias Helper = MinecraftWrapper

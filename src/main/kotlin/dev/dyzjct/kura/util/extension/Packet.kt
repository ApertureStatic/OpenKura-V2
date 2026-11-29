package dev.dyzjct.kura.util.extension

import dev.dyzjct.kura.util.math.toVec3d
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.manager.CrystalManager
import dev.dyzjct.kura.module.modules.player.PacketMine.BlockData
import dev.dyzjct.kura.module.modules.player.PacketMine.PacketType
import dev.dyzjct.kura.util.player.RotationUtils.getRotationToVec2f
import net.minecraft.client.multiplayer.prediction.PredictiveAction
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.core.BlockPos

fun SafeClientEvent.position(yOffset: Int = 0, onGround: Boolean = false): ServerboundMovePlayerPacket.Pos {
    return ServerboundMovePlayerPacket.Pos(
        player.x,
        player.y + yOffset,
        player.z,
        onGround,
        player.horizontalCollision
    )
}

fun SafeClientEvent.position(
    yOffset: Double = 0.0,
    onGround: Boolean = false
): ServerboundMovePlayerPacket.Pos {
    return ServerboundMovePlayerPacket.Pos(
        player.x,
        player.y + yOffset,
        player.z,
        onGround,
        player.horizontalCollision
    )
}

fun SafeClientEvent.positionRotation(yOffset: Double = 0.0, onGround: Boolean = false): ServerboundMovePlayerPacket.PosRot {
    return ServerboundMovePlayerPacket.PosRot(
        player.x,
        player.y + yOffset,
        player.z,
        CrystalManager.rotation.x,
        90f,
        onGround,
        player.horizontalCollision
    )
}

fun SafeClientEvent.positionRotation(
    yOffset: Double = 0.0,
    blockPos: BlockPos,
    onGround: Boolean = false
): ServerboundMovePlayerPacket.PosRot {
    return ServerboundMovePlayerPacket.PosRot(
        player.x,
        player.y + yOffset,
        player.z,
        getRotationToVec2f(blockPos.toVec3d()).x,
        getRotationToVec2f(blockPos.toVec3d()).y,
        onGround,
        player.horizontalCollision
    )
}

fun SafeClientEvent.minePacket(actionType: PacketType, blockData: BlockData, sequence: Int): ServerboundPlayerActionPacket {
    return ServerboundPlayerActionPacket(
        actionType.action,
        blockData.blockPos,
        blockData.facing,
        sequence
    )
}

fun SafeClientEvent.sendSequencedPacket(world: ClientLevel, packetCreator: PredictiveAction) {
    playerController.ensureHasSentCarriedItem()
    playerController.startPrediction(world, packetCreator)
}

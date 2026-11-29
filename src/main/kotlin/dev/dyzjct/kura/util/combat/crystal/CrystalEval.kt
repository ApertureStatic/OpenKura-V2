package dev.dyzjct.kura.util.combat.crystal

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.concurrent.atomic.AtomicInteger

object CrystalEval {
    private val PARALLELISM = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)

    data class BaseJob(val index: Int, val explosion: Vec3)

    data class Row(val index: Int, val self: Float, val exposure: Float, val targets: FloatArray)

    fun evaluate(
        snapshot: CrystalBlockSnapshot,
        selfBox: AABB,
        selfPos: Vec3,
        selfDefense: CrystalDamageEngine.Defense,
        targetBoxes: Array<AABB>,
        targetPos: Array<Vec3>,
        targetsDefense: Array<CrystalDamageEngine.Defense>,
        jobs: List<BaseJob>,
        onlyFirst: Boolean
    ): Array<Row?> {
        if (jobs.isEmpty()) return emptyArray()

        val out = arrayOfNulls<Row>(jobs.size)
        val cursor = AtomicInteger(0)
        val chunk = ((jobs.size + PARALLELISM - 1) / PARALLELISM).coerceAtLeast(1)

        runBlocking {
            (0 until PARALLELISM).map {
                async(Dispatchers.Default) {
                    while (true) {
                        val start = cursor.getAndAdd(chunk)
                        if (start >= jobs.size) break
                        val end = minOf(start + chunk, jobs.size)

                        for (i in start until end) {
                            val job = jobs[i]
                            val self = CrystalDamageEngine.damage(
                                snapshot, selfDefense, selfBox, selfPos, job.explosion
                            )

                            val n = if (onlyFirst) 1 else targetBoxes.size
                            val dmg = FloatArray(n)
                            var exposure = 1.0f

                            for (t in 0 until n) {
                                dmg[t] = CrystalDamageEngine.damage(
                                    snapshot, targetsDefense[t],
                                    targetBoxes[t], targetPos[t], job.explosion
                                )
                                if (t == 0) {
                                    exposure = CrystalDamageEngine.exposure(
                                        snapshot, targetBoxes[t], targetPos[t], job.explosion
                                    )
                                }
                            }

                            out[i] = Row(job.index, self, exposure, dmg)
                        }
                    }
                }
            }.awaitAll()
        }

        return out
    }

    fun batchDamage(
        snapshot: CrystalBlockSnapshot,
        box: AABB,
        pos: Vec3,
        defense: CrystalDamageEngine.Defense,
        explosions: Array<Vec3>
    ): FloatArray {
        val out = FloatArray(explosions.size)
        if (explosions.isEmpty()) return out

        if (explosions.size < PARALLELISM * 4) {
            for (i in explosions.indices) {
                out[i] = CrystalDamageEngine.damage(snapshot, defense, box, pos, explosions[i])
            }
            return out
        }

        val cursor = AtomicInteger(0)
        val chunk = ((explosions.size + PARALLELISM - 1) / PARALLELISM).coerceAtLeast(1)

        runBlocking {
            (0 until PARALLELISM).map {
                async(Dispatchers.Default) {
                    while (true) {
                        val start = cursor.getAndAdd(chunk)
                        if (start >= explosions.size) break
                        val end = minOf(start + chunk, explosions.size)
                        for (i in start until end) {
                            out[i] = CrystalDamageEngine.damage(snapshot, defense, box, pos, explosions[i])
                        }
                    }
                }
            }.awaitAll()
        }
        return out
    }

    fun batchExposure(
        snapshot: CrystalBlockSnapshot,
        box: AABB,
        pos: Vec3,
        explosions: Array<Vec3>
    ): FloatArray {
        val out = FloatArray(explosions.size)
        if (explosions.isEmpty()) return out

        if (explosions.size < PARALLELISM * 4) {
            for (i in explosions.indices) {
                out[i] = CrystalDamageEngine.exposure(snapshot, box, pos, explosions[i])
            }
            return out
        }

        val cursor = AtomicInteger(0)
        val chunk = ((explosions.size + PARALLELISM - 1) / PARALLELISM).coerceAtLeast(1)

        runBlocking {
            (0 until PARALLELISM).map {
                async(Dispatchers.Default) {
                    while (true) {
                        val start = cursor.getAndAdd(chunk)
                        if (start >= explosions.size) break
                        val end = minOf(start + chunk, explosions.size)
                        for (i in start until end) {
                            out[i] = CrystalDamageEngine.exposure(snapshot, box, pos, explosions[i])
                        }
                    }
                }
            }.awaitAll()
        }
        return out
    }

    fun parallelism(): Int = PARALLELISM
}

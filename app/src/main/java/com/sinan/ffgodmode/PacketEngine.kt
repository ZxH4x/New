package com.sinan.ffgodmode

import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.hypot

data class Entity(
    val id: Int,
    val x: Float, val y: Float, val z: Float,
    val headX: Float, val headY: Float, val headZ: Float,
    val hp: Int,
    val team: Int
)

object PacketEngine {
    private const val TAG = "FFGodMode"
    var MAGIC: Int = 0xFFFF
    var STATE_TYPE: Int = 2
    var STATE_ENTITY_COUNT_OFFSET: Int = 8
    var STATE_ENTITY_START_OFFSET: Int = 12
    var ENTITY_STRIDE: Int = 28
    var ENTITY_ID_OFFSET: Int = 0
    var ENTITY_X_OFFSET: Int = 4
    var ENTITY_Y_OFFSET: Int = 8
    var ENTITY_Z_OFFSET: Int = 12
    var ENTITY_HEAD_X_OFFSET: Int = 16
    var ENTITY_HEAD_Y_OFFSET: Int = 20
    var ENTITY_HEAD_Z_OFFSET: Int = 24
    var ENTITY_HP_OFFSET: Int = 2
    var ENTITY_TEAM_OFFSET: Int = 3

    val entities = mutableMapOf<Int, Entity>()

    fun reset() { entities.clear() }

    fun feed(payload: ByteArray) {
        if (payload.size < 5) return
        val buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        val magic = buf.getShort(0).toInt() and 0xFFFF
        if (magic != MAGIC) return
        val type = buf.get(4).toInt() and 0xFF
        Log.d(TAG, "packet type=$type len=${payload.size}")
        if (type == STATE_TYPE) parseState(buf, payload)
    }

    private fun parseState(buf: ByteBuffer, payload: ByteArray) {
        if (payload.size < STATE_ENTITY_START_OFFSET) return
        val count = buf.getShort(STATE_ENTITY_COUNT_OFFSET).toInt() and 0xFFFF
        val local = mutableMapOf<Int, Entity>()
        for (i in 0 until count) {
            val base = STATE_ENTITY_START_OFFSET + i * ENTITY_STRIDE
            if (base + ENTITY_STRIDE > payload.size) break
            val e = ByteBuffer.wrap(payload, base, ENTITY_STRIDE).order(ByteOrder.LITTLE_ENDIAN)
            val id = e.getInt(ENTITY_ID_OFFSET)
            val hp = e.get(ENTITY_HP_OFFSET).toInt() and 0xFF
            val team = e.get(ENTITY_TEAM_OFFSET).toInt() and 0xFF
            val x = e.getFloat(ENTITY_X_OFFSET)
            val y = e.getFloat(ENTITY_Y_OFFSET)
            val z = e.getFloat(ENTITY_Z_OFFSET)
            val hx = e.getFloat(ENTITY_HEAD_X_OFFSET)
            val hy = e.getFloat(ENTITY_HEAD_Y_OFFSET)
            val hz = e.getFloat(ENTITY_HEAD_Z_OFFSET)
            local[id] = Entity(id, x, y, z, hx, hy, hz, hp, team)
        }
        entities.clear()
        entities.putAll(local)
    }

    fun nearestEntity(localX: Float, localZ: Float, localTeam: Int): Entity? =
        entities.values
            .filter { it.hp > 0 && it.team != localTeam }
            .minByOrNull { hypot(it.x - localX, it.z - localZ) }
}

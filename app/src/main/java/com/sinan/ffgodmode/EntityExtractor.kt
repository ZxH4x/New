package com.sinan.ffgodmode

import java.nio.ByteBuffer
import java.nio.ByteOrder

object EntityExtractor {
    data class Entity(val x: Float, val y: Float, val z: Float)

    val entities = mutableListOf<Entity>()

    fun extract(tree: Any?) {
        val floats = mutableListOf<Float>()
        collectFloats(tree, floats)
        val list = mutableListOf<Entity>()
        var i = 0
        while (i + 2 < floats.size) {
            list.add(Entity(floats[i], floats[i + 1], floats[i + 2]))
            i += 3
        }
        if (list.isNotEmpty()) {
            entities.clear()
            entities.addAll(list)
        }
    }

    fun clear() { entities.clear() }

    private fun collectFloats(node: Any?, out: MutableList<Float>) {
        when (node) {
            is Map<*, *> -> {
                val type = node["type"] as? String
                if (type == "32bit") {
                    val hex = node["value"] as? String
                    if (hex != null && hex.length == 8) {
                        val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                        val f = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).float
                        if (!f.isNaN() && !f.isInfinite()) out.add(f)
                    }
                }
                node.values.forEach { collectFloats(it, out) }
            }
            is List<*> -> node.forEach { collectFloats(it, out) }
        }
    }
}

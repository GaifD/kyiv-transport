package com.gaifd.kyivtransport.data

import org.json.JSONObject

/** Что за машина: модель, низкий ли пол, сочленённая ли («гармошка»), год выпуска. */
data class Model(val name: String, val lowFloor: Boolean, val articulated: Boolean, val year: Int?)

/** Модели по бортовым номерам из реестра транспорта Киева. Собирает tools/fleet.py. */
class Fleet private constructor(private val cars: Map<String, Model>) {
    val size: Int get() = cars.size

    /** Один и тот же номер бывает и у троллейбуса, и у автобуса, поэтому ищем вместе с видом. */
    fun of(v: Vehicle): Model? = v.board?.let { cars["${v.kind.code}_${it.trim().trimStart('0')}"] }

    companion object {
        val EMPTY = Fleet(emptyMap())

        /** null — моделей в файле нет: его собрали до того, как они появились. */
        fun parse(j: JSONObject?): Fleet? {
            val models = j?.optJSONArray("models") ?: return null
            val cars = j.optJSONObject("cars") ?: return null
            val out = HashMap<String, Model>(cars.length() * 2)
            for (key in cars.keys()) {
                val c = cars.getJSONArray(key)
                val m = models.getJSONArray(c.getInt(0))
                out[key] = Model(m.getString(0), m.getInt(1) == 1, m.getInt(2) == 1, c.getInt(1).takeIf { it > 0 })
            }
            return Fleet(out)
        }
    }
}

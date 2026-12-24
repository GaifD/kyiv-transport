package com.gaifd.kyivtransport

import com.gaifd.kyivtransport.data.Kind
import com.gaifd.kyivtransport.data.Network
import com.gaifd.kyivtransport.data.Vehicle
import java.io.File
import java.util.zip.GZIPInputStream

object Fake {
    val net: Network by lazy {
        Network.parse(GZIPInputStream(File("src/main/assets/routes.bin").inputStream()).use { it.readBytes().toString(Charsets.UTF_8) })
    }

    /** Настоящие борта, все — сочленённые с низким полом: маршруты меняются, а проверка не должна от них зависеть. */
    private val boards = mapOf(Kind.TRAM to "5014", Kind.TROLLEY to "4376", Kind.BUS to "4664")

    /** По машине на каждые ~4 км каждого направления, стоят точно на линиях. */
    fun vehicles(nowSec: Long = System.currentTimeMillis() / 1000): List<Vehicle> {
        var n = 0
        return net.routes.filter { it.kind != Kind.METRO }.flatMap { r ->
            r.dirs.flatMap { l ->
                generateSequence(900.0) { it + 4000 }.takeWhile { it < l.length - 200 }.map { m ->
                    val (la, lo) = l.pointAt(m)
                    n++
                    Vehicle(
                        "v$n", r.kind, r.number, r.id, boards[r.kind], la, lo,
                        l.project(la, lo).heading.toFloat(), 12f + n % 20, nowSec - n % 70,
                    )
                }
            }
        }
    }
}

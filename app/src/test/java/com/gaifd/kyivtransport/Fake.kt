package com.gaifd.kyivtransport

import com.gaifd.kyivtransport.data.Network
import com.gaifd.kyivtransport.data.Vehicle
import java.io.File
import java.util.zip.GZIPInputStream

object Fake {
    val net: Network by lazy {
        Network.parse(GZIPInputStream(File("src/main/assets/routes.bin").inputStream()).use { it.readBytes().toString(Charsets.UTF_8) })
    }

    /** По машине на каждые ~4 км каждого направления, стоят точно на линиях. */
    fun vehicles(nowSec: Long = System.currentTimeMillis() / 1000): List<Vehicle> {
        var n = 0
        return net.routes.flatMap { r ->
            r.dirs.flatMap { l ->
                generateSequence(900.0) { it + 4000 }.takeWhile { it < l.length - 200 }.map { m ->
                    val (la, lo) = l.pointAt(m)
                    n++
                    Vehicle(
                        "v$n", r.kind, r.number, r.id, "${1000 + n}", la, lo,
                        l.project(la, lo).heading.toFloat(), 12f + n % 20, nowSec - n % 70,
                    )
                }
            }
        }
    }
}

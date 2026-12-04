package org.retros.console.emulation.catalog

import java.math.BigInteger

/** Numeric release components (up to four), then SemVer prerelease precedence. Build metadata has no precedence. */
object CoreVersions {
    fun compare(first: String, second: String): Int {
        fun parts(version: String): Pair<List<BigInteger>, List<String>> {
            require(version.length <= 64 && version.matches(Regex("[0-9]+(?:\\.[0-9]+){0,3}(?:-[A-Za-z0-9.-]+)?(?:\\+[A-Za-z0-9.-]+)?"))) { "Invalid core version" }
            val release = version.substringBefore('+').substringBefore('-').split('.').map(::BigInteger)
            val prerelease = version.substringBefore('+').substringAfter('-', "").let { if (it.isEmpty()) emptyList() else it.split('.') }
            require(prerelease.none(String::isEmpty)) { "Invalid prerelease version" }
            return (release + List(4 - release.size) { BigInteger.ZERO }) to prerelease
        }
        val (a, preA) = parts(first)
        val (b, preB) = parts(second)
        for (index in a.indices) a[index].compareTo(b[index]).takeIf { it != 0 }?.let { return it }
        if (preA.isEmpty() || preB.isEmpty()) return when { preA.isEmpty() && preB.isEmpty() -> 0; preA.isEmpty() -> 1; else -> -1 }
        for (index in 0 until minOf(preA.size, preB.size)) {
            val x = preA[index]; val y = preB[index]
            val numericX = x.all(Char::isDigit); val numericY = y.all(Char::isDigit)
            val comparison = when { numericX && numericY -> BigInteger(x).compareTo(BigInteger(y)); numericX -> -1; numericY -> 1; else -> x.compareTo(y) }
            if (comparison != 0) return comparison
        }
        return preA.size.compareTo(preB.size)
    }

    /** A precedence tie between different builds needs a pin or an explicit recommended build. */
    fun default(cores: List<CoreDescriptor>): CoreDescriptor? {
        val recommended = cores.filter { it.recommended }
        if (recommended.size == 1) return recommended.single()
        val pool = recommended.ifEmpty { cores }
        val highest = pool.maxWithOrNull { first, second -> compare(first.version, second.version) } ?: return null
        return pool.filter { compare(it.version, highest.version) == 0 }.singleOrNull()
    }
}

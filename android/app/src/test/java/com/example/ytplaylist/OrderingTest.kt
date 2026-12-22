package com.example.ytplaylist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class OrderingTest {
    @Test fun `같은 가수가 연달아 나오지 않아요`() {
        val names = List(40) { listOf("a", "b", "c", "d")[it % 4] }
        repeat(50) { seed ->
            val order = names.indices.shuffled(Random(seed))
            val out = ShuffleSmart.spread(order, "a") { names[it] }
            assertEquals(order.toSet(), out.toSet())
            assertEquals(order.size, out.size)
            assertTrue(names[out[0]] != "a")
            // 가수가 고르게 있으면 끝의 몇 곡을 빼고는 겹치지 않아요
            val clash = out.zipWithNext().count { (x, y) -> names[x] == names[y] }
            assertTrue("겹침 $clash", clash <= 4)
        }
    }

    @Test fun `한 가수뿐이거나 이름이 없으면 순서를 지켜요`() {
        assertEquals(listOf(3, 1, 2), ShuffleSmart.spread(listOf(3, 1, 2), "a") { "a" })
        assertEquals(listOf(3, 1, 2), ShuffleSmart.spread(listOf(3, 1, 2), "") { "" })
    }

    @Test fun `빼는 부분은 합쳐서 기억해요`() {
        assertEquals(listOf(1000L..5000L, 9000L..9500L), SongPrefs.mergeCuts(listOf(9000L..9500L, 1000L..3000L, 2500L..5000L)))
        assertEquals(listOf(10L..20L), SongPrefs.parseCuts("10-20,30-5,엉망"))
        assertEquals(emptyList<LongRange>(), SongPrefs.parseCuts(null))
    }
}

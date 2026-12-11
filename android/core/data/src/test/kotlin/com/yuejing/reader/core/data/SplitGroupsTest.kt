package com.yuejing.reader.core.data

import kotlin.test.Test
import kotlin.test.assertEquals

class SplitGroupsTest {
    @Test
    fun splitsTrimsDedupesAndSorts() {
        assertEquals(listOf("a", "b", "c"), splitGroups(listOf("c, b", null, "a，b", " ", "")))
    }
}

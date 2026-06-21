package com.aiearbudmemory

import com.aiearbudmemory.rag.FtsQueryBuilder
import com.aiearbudmemory.rag.SearchText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FtsQueryBuilderTest {
    @Test
    fun tokenizesChineseForFtsPrefixSearch() {
        assertEquals(listOf("蓝", "牙", "耳", "机", "项", "目"), SearchText.tokens("蓝牙耳机 项目"))

        val query = FtsQueryBuilder.build("蓝牙耳机")
        assertTrue(query.contains("蓝*"))
        assertTrue(query.contains("牙*"))
    }

    @Test
    fun ignoresPunctuationOnlyQuery() {
        assertEquals("", FtsQueryBuilder.build("！？ "))
    }
}


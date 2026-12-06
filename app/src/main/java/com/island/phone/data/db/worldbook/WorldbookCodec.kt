package com.island.phone.data.db.worldbook

import org.json.JSONArray

// 条目里「绑定的编号列表」存成文字形式的数组，比如 [1,12]。读不出来就当作空，重复的只留一个，先后顺序不变。
object WorldbookIdList {
    fun parse(text: String?): List<Long> {
        if (text.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(text)
            val out = ArrayList<Long>()
            for (i in 0 until array.length()) out.add(array.getLong(i))
            out.distinct()
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun format(ids: List<Long>): String {
        val array = JSONArray()
        ids.distinct().forEach { array.put(it) }
        return array.toString()
    }
}

// 条目里的关键词列表，同样存成文字形式的数组。前后空格去掉，空的丢掉，重复的只留一个
object WorldbookKeywords {
    fun parse(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(text)
            val out = ArrayList<String>()
            for (i in 0 until array.length()) {
                val word = array.getString(i).trim()
                if (word.isNotEmpty()) out.add(word)
            }
            out.distinct()
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun format(words: List<String>): String {
        val array = JSONArray()
        words.map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEach { array.put(it) }
        return array.toString()
    }
}

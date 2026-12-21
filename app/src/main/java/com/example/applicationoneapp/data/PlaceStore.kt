package com.example.applicationoneapp.data

/**
 * 圈子动态的「地点」标记——仿话题标签的交互，但不改 Supabase 表结构：
 * 地点以标记写进 content 字段，与 LibraryStore 的关联资料标记共存。
 *
 * content 固定顺序：正文 → [unihub:place] 地点 → [unihub:library] 资料。
 * 展示时先 splitLink 再 splitPlace，两个标记互不干扰。
 */
object PlaceStore {

    const val PLACE_MARK = "\n\n[unihub:place] "
    private const val NEXT_MARK = "\n\n[unihub:"

    /** 美食探店常用的地点快捷项；用户也可以自己输入 */
    val SUGGESTIONS: List<String> = listOf(
        "一食堂", "二食堂", "三食堂", "校内美食街", "东门小吃街", "图书馆咖啡厅",
    )

    data class PlacedContent(
        val body: String,
        val place: String,
    )

    /** 给正文挂上地点标记；place 为空则只去掉旧标记。地点永远插在资料标记之前。 */
    fun attachPlace(content: String, place: String): String {
        val body = splitPlace(content).body.trim()
        val clean = place.replace(Regex("[\\r\\n]+"), " ").trim()
        if (clean.isEmpty()) return body
        val linkIdx = body.lastIndexOf(LibraryStore.LINK_MARK)
        return if (linkIdx >= 0) {
            body.substring(0, linkIdx).trimEnd() + PLACE_MARK + clean + body.substring(linkIdx)
        } else {
            body + PLACE_MARK + clean
        }
    }

    /** 拆出正文与地点；没有标记时 place 为空。保留后面的资料标记不动。 */
    fun splitPlace(content: String): PlacedContent {
        val idx = content.lastIndexOf(PLACE_MARK)
        if (idx < 0) return PlacedContent(content, "")
        val after = idx + PLACE_MARK.length
        var end = content.length
        val next = content.indexOf(NEXT_MARK, after)
        if (next >= 0) end = next
        val place = content.substring(after, end).trim()
        val body = content.substring(0, idx) + content.substring(end)
        return PlacedContent(body, place)
    }
}

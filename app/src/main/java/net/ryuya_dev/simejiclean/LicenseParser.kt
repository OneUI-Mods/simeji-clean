package net.ryuya_dev.simejiclean

internal object LicenseParser {
    private val heading = Regex("(?m)^===== ([^\\r\\n]+) =====\\r?\\n\\r?\\n")

    data class Component(
        val id: String, val title: String, val version: String,
        val license: String, val notice: String?, val body: String,
    )

    fun parse(catalog: String, notices: String): List<Component> {
        val headings = heading.findAll(notices).toList()
        require(headings.isNotEmpty()) { "Missing license sections" }
        val header = notices.substring(0, headings.first().range.first).trim()
        val sections = mutableMapOf<String, String>()
        headings.forEachIndexed { index, match ->
            val file = match.groupValues[1]
            val start = match.range.last + 1
            // 区切りのために付加された改行だけを外し、原文の改行と空白は残す。
            val next = headings.getOrNull(index + 1)
            var end = next?.let { it.range.first - 1 } ?: notices.length
            if (end > start && next != null && notices[end - 1] == '\r') end--
            require(end > start && file !in sections) { file }
            sections[file] = notices.substring(start, end)
        }
        val items = catalog.lineSequence().filterNot { it.isBlank() || it.startsWith('#') }.map { row ->
            val fields = row.split('\t')
            val coordinate = fields.first().split(':')
            require(fields.size == 4 && coordinate.size == 3 && coordinate.last().isNotEmpty()) { row }
            val (id, license, file, url) = fields
            val notice = listOf(header, id, license, url).joinToString("\n")
            Component(id, coordinate[1], coordinate[2], license, notice, requireNotNull(sections[file]) { file })
        }.toList()
        require(items.isNotEmpty()) { "Empty license catalog" }
        return items
    }
}

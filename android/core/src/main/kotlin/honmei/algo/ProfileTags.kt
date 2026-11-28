package honmei.algo

import honmei.*

/**
 * 自述口味：读你哔咔主页的简介，找出里面提到的标签。
 * 词典 = 两站真实出现过、至少 3 本作品用过的标签（各种写法先转简体、统一别名）。
 * 紧挨着“无 / 不 / 勿 / 雷”之类的，或者写在“雷点：”“不吃：”后面的，算作不想看。
 * 会犯错：错了就去拉黑标签，或者改简介后重新导入。
 */
object ProfileTags {
    const val KEY = "profile:pica"
    private val FORMAT = setOf("长篇", "短篇", "同人", "全彩", "黑白", "单行本", "cg", "汉化", "中文", "日文", "英文", "无修正", "杂志", "合集")
    private val NEG_BEFORE = listOf("无", "不", "非", "勿", "雷", "没", "拒", "讨厌", "反感", "排斥", "no ", "not ")
    private val NEG_AFTER = listOf("雷", "勿", "退散", "慎", "不要", "不行", "不吃", "不看", "不喜", "滚", "别")
    private val NEG_SECTION = listOf("雷点", "雷区", "地雷", "不吃", "不要", "不喜欢", "讨厌", "勿扰", "拒绝", "避雷", "雷：", "雷:")
    private val SEG = Regex("[。；;！!\\n\\r]+")

    class Result(val liked: List<String>, val disliked: List<String>)

    /** 词典：表面写法 → 归一后的标签。 */
    fun vocab(db: DB): Map<String, String> {
        val works = db.collection() + TasteData.backgroundWorks(db)
        val count = HashMap<String, Int>()
        for (w in works) for (t in Norm.normTags(w.tags)) count.merge(t, 1, Int::plus)
        val out = HashMap<String, String>()
        fun add(surface0: String, n: String) {
            val s = Norm.lower(Norm.toSimplified(surface0)).trim()
            if (s.length < 2 || n in FORMAT || (count[n] ?: 0) < 3) return
            out.putIfAbsent(s, n)
        }
        for (w in works) for (raw in w.tags) { val n = Norm.normTag(raw) ?: continue; add(raw, n); add(n, n) }
        for ((t, near) in NearTags.table) { add(t, t); for ((n, _) in near) add(n, n) }
        return out
    }

    private fun isAscii(s: String) = s.all { it.code < 128 }

    fun extract(text0: String, vocab: Map<String, String>): Result {
        val text = Norm.lower(Norm.toSimplified(text0))
        if (text.isBlank()) return Result(emptyList(), emptyList())
        val taken = BooleanArray(text.length)
        val liked = LinkedHashSet<String>(); val disliked = LinkedHashSet<String>()
        // 先长后短：“女性支配”命中后，里面的“支配”不再单独算
        for ((surface, tag) in vocab.entries.sortedByDescending { it.key.length }) {
            var from = 0
            while (true) {
                val i = text.indexOf(surface, from); if (i < 0) break
                from = i + 1
                val end = i + surface.length
                if ((i until end).any { taken[it] }) continue
                if (isAscii(surface)) {
                    val l = text.getOrNull(i - 1); val r = text.getOrNull(end)
                    if ((l != null && l.isLetterOrDigit() && l.code < 128) || (r != null && r.isLetterOrDigit() && r.code < 128)) continue
                }
                for (k in i until end) taken[k] = true
                val before = text.substring(maxOf(0, i - 4), i)
                val after = text.substring(end, minOf(text.length, end + 6))
                val segStart = SEG.findAll(text.substring(0, i)).lastOrNull()?.range?.last?.plus(1) ?: 0
                val seg = text.substring(segStart, i)
                val neg = NEG_BEFORE.any { before.endsWith(it) || before.endsWith(it + " ") } ||
                    NEG_AFTER.any { after.trimStart().startsWith(it) } || NEG_SECTION.any { it in seg }
                if (neg) disliked.add(tag) else liked.add(tag)
            }
        }
        liked.removeAll(disliked)
        return Result(liked.take(8), disliked.take(8))
    }

    fun update(db: DB, slogan: String) {
        val r = extract(slogan, vocab(db))
        db.kvSet(KEY, mapOf("slogan" to slogan, "at" to now(), "liked" to r.liked, "disliked" to r.disliked))
    }

    fun load(db: DB): Result {
        val m = db.kvGet(KEY).obj()
        return Result(m["liked"].strList(), m["disliked"].strList())
    }

    fun view(db: DB): Map<String, Any?>? {
        val m = db.kvGet(KEY).obj()
        if (m.isEmpty()) return null
        return mapOf("slogan" to m["slogan"].str(), "liked" to m["liked"].strList(), "disliked" to m["disliked"].strList())
    }
}

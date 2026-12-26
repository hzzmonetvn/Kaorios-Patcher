package com.kaorios.patcher.domain.actions.smali

/**
 * Port của `patch_name_value_cache` từ `kaorios_patcher.py`.
 *
 * `Settings$NameValueCache.getStringForUser(ContentResolver, String, I)String`
 * nhận hook ở entry: hook trả về String thì trả luôn, trả null thì rơi xuống
 * logic gốc. Hook boolean ABI của bản cũ bị từ chối, không tự ý gỡ.
 */
object NameValueCachePatch {

    private const val METHOD =
        "getStringForUser(Landroid/content/ContentResolver;Ljava/lang/String;I)Ljava/lang/String;"
    private const val HOOK =
        "Landroid/security/kaorios/KaoriosHook;->shouldHideDevStatusFromNameValueCache" +
            "(Landroid/content/ContentResolver;Ljava/lang/String;I)Ljava/lang/String;"
    private const val LEGACY_HOOK_BOOL =
        "Landroid/security/kaorios/KaoriosHook;->shouldHideDevStatusFromNameValueCache" +
            "(Landroid/content/ContentResolver;Ljava/lang/String;I)Z"
    private const val LABEL = ":cond_kaorios_settings_stock"
    private const val WS_OR_META =
        "(?:\\s|(?:(?:#|\\.(?:line|local|end local|restart local)\\b)[^\\r\\n]*))+"
    private const val ENTRY_WS_OR_META =
        "(?:\\s|(?:(?:#|\\.(?:line|local|end local|restart local|prologue|epilogue)\\b)[^\\r\\n]*))*"

    private val HEADER_FLAGS = Regex("\\b(static|abstract|native)\\b")
    private val REGISTER_DIRECTIVE = Regex("\\.(registers|locals)\\s+(\\d+)")
    private val LEGACY_HOOK_RE = Regex(
        "(?m)^\\s*invoke-static(?:/range)?[ \\t]+\\{[^}\\r\\n]*\\},[ \\t]*" +
            Regex.escape(LEGACY_HOOK_BOOL) + "[ \\t]*(?:#[^\\r\\n]*)?[ \\t\\r]*$"
    )
    private val LEGACY_ENTRY_NULL_GUARD_RE = Regex(
        "^if-eqz\\s+p[12],\\s*(:[\\w$-]+)(?:\\s*#.*)?$"
    )
    private val LEGACY_INVOKE_P1_P3_RE = Regex(
        "^invoke-static(?:/range)?\\s*\\{(?:p1,\\s*p2,\\s*p3|p1\\s*\\.\\.\\s*p3)\\},\\s*" +
            Regex.escape(LEGACY_HOOK_BOOL) + "(?:\\s*#.*)?$"
    )
    private val MOVE_RESULT_RE = Regex("^move-result\\s+([vp]\\d+)(?:\\s*#.*)?$")
    private val IF_EQZ_RE = Regex("^if-eqz\\s+([vp]\\d+),\\s*(:[\\w$-]+)(?:\\s*#.*)?$")
    private val IF_NEZ_RE = Regex("^if-nez\\s+([vp]\\d+),\\s*(:[\\w$-]+)(?:\\s*#.*)?$")
    private val GOTO_RE = Regex("^goto(?:/16|/32)?\\s+(:[\\w$-]+)(?:\\s*#.*)?$")
    private val LABEL_DEF_RE = Regex("^(:[\\w$-]+)(?:\\s*#.*)?$")
    private val LABEL_TOKEN_RE = Regex(":[A-Za-z0-9_$-]+")
    private val CONST_STRING_RE = Regex("^const-string(?:/jumbo)?\\s+[vp]\\d+,\\s*\"(?:[^\"\\\\]|\\\\.)*\"(?:\\s*#.*)?$")
    private val CONST_ZERO_RE = Regex("^const/4\\s+[vp]\\d+,\\s*0x0(?:\\s*#.*)?$")
    private val STRING_EQUALS_RE = Regex(
        "^invoke-virtual(?:/range)?\\s*\\{[^}]*\\},\\s*Ljava/lang/String;->equals\\(Ljava/lang/Object;\\)Z(?:\\s*#.*)?$"
    )
    private val RETURN_OBJECT_RE = Regex("^return-object\\s+[vp]\\d+(?:\\s*#.*)?$")
    private val UNCOND_EXIT_RE = Regex("^(?:return(?:-wide|-object)?\\b|throw\\b|goto(?:/16|/32)?\\b)")

    private data class LineSpan(val start: Int, val end: Int, val text: String)

    private fun splitLinesWithSpans(text: String): List<LineSpan> {
        val result = mutableListOf<LineSpan>()
        var pos = 0
        while (pos < text.length) {
            val nl = text.indexOf('\n', pos)
            val end = if (nl < 0) text.length else nl + 1
            result += LineSpan(pos, end, text.substring(pos, end))
            pos = end
        }
        return result
    }

    private fun isIgnorableMeta(trimmed: String): Boolean =
        trimmed.isEmpty() ||
            trimmed.startsWith("#") ||
            trimmed.startsWith(".line ") ||
            trimmed.startsWith(".local ") ||
            trimmed.startsWith(".end local") ||
            trimmed.startsWith(".restart local") ||
            trimmed.startsWith(".prologue") ||
            trimmed.startsWith(".epilogue")

    private fun nextRealLine(lines: List<LineSpan>, startIdx: Int): Int? {
        var i = startIdx
        while (i < lines.size) {
            val t = lines[i].text.trim()
            if (!isIgnorableMeta(t)) return i
            i++
        }
        return null
    }

    private fun isSafeLegacyBodyInstruction(trimmed: String): Boolean =
        CONST_STRING_RE.matches(trimmed) ||
            CONST_ZERO_RE.matches(trimmed) ||
            STRING_EQUALS_RE.matches(trimmed) ||
            MOVE_RESULT_RE.matches(trimmed) ||
            RETURN_OBJECT_RE.matches(trimmed)

    private fun branchTargetOf(trimmed: String): String? =
        IF_EQZ_RE.matchEntire(trimmed)?.groupValues?.get(2)
            ?: IF_NEZ_RE.matchEntire(trimmed)?.groupValues?.get(2)
            ?: GOTO_RE.matchEntire(trimmed)?.groupValues?.get(1)

    private fun stripLegacyBooleanEntryHook(body: String, entryOffset: Int): String? {
        if (body.split("KaoriosHook;").size - 1 != 1) return null
        val lines = splitLinesWithSpans(body)
        val entryLineIdx = lines.indexOfFirst { it.start >= entryOffset }.takeIf { it >= 0 } ?: return null
        val firstReal = nextRealLine(lines, entryLineIdx) ?: return null
        val firstTrim = lines[firstReal].text.trim()

        // Optional null guard in Case A: if-eqz p1/p2, :stock
        val guardLabel = LEGACY_ENTRY_NULL_GUARD_RE.matchEntire(firstTrim)?.groupValues?.get(1)
        val invokeIdx = if (guardLabel != null) {
            nextRealLine(lines, firstReal + 1) ?: return null
        } else {
            firstReal
        }
        if (!LEGACY_INVOKE_P1_P3_RE.matches(lines[invokeIdx].text.trim())) return null

        val moveIdx = nextRealLine(lines, invokeIdx + 1) ?: return null
        val resReg = MOVE_RESULT_RE.matchEntire(lines[moveIdx].text.trim())?.groupValues?.get(1) ?: return null

        val branchIdx = nextRealLine(lines, moveIdx + 1) ?: return null
        val branchTrim = lines[branchIdx].text.trim()

        // Case A: inline early return at entry via if-eqz <resReg>, :stock
        IF_EQZ_RE.matchEntire(branchTrim)?.let { m ->
            if (m.groupValues[1] != resReg) return null
            val stockLabel = m.groupValues[2]
            if (guardLabel != null && guardLabel != stockLabel) return null
            if (stockLabel.startsWith(":try_start_") || stockLabel.startsWith(":try_end_")) return null

            val defIndices = lines.indices.filter {
                LABEL_DEF_RE.matchEntire(lines[it].text.trim())?.groupValues?.get(1) == stockLabel
            }
            if (defIndices.size != 1) return null
            val stockIdx = defIndices[0]
            if (stockIdx <= branchIdx) return null

            val internalLabels = mutableSetOf<String>()
            for (i in (branchIdx + 1) until stockIdx) {
                val t = lines[i].text.trim()
                if (isIgnorableMeta(t)) continue
                val lbl = LABEL_DEF_RE.matchEntire(t)?.groupValues?.get(1) ?: continue
                if (lbl.startsWith(":try_start_") || lbl.startsWith(":try_end_")) return null
                internalLabels += lbl
            }
            val allowedLabels = internalLabels + stockLabel

            var lastRealTrim: String? = null
            for (i in (branchIdx + 1) until stockIdx) {
                val t = lines[i].text.trim()
                if (isIgnorableMeta(t)) continue
                val lbl = LABEL_DEF_RE.matchEntire(t)?.groupValues?.get(1)
                if (lbl != null) {
                    if (lbl !in internalLabels) return null
                    continue
                }
                val target = branchTargetOf(t)
                if (target != null) {
                    if (target !in allowedLabels) return null
                    lastRealTrim = t
                    continue
                }
                if (!isSafeLegacyBodyInstruction(t)) return null
                lastRealTrim = t
            }
            if (lastRealTrim == null || !RETURN_OBJECT_RE.matches(lastRealTrim)) return null

            val sliceStart = lines[entryLineIdx].start
            val sliceEnd = lines[stockIdx].end
            val outside = body.substring(0, sliceStart) + body.substring(sliceEnd)
            val outsideLabels = LABEL_TOKEN_RE.findAll(outside).map { it.value }.toSet()
            if (allowedLabels.any { it in outsideLabels }) return null

            return outside
        }

        // Case B: outlined cold return via if-nez <resReg>, :hide
        if (guardLabel != null) return null
        val ifNezMatch = IF_NEZ_RE.matchEntire(branchTrim) ?: return null
        if (ifNezMatch.groupValues[1] != resReg) return null
        val hideLabel = ifNezMatch.groupValues[2]
        if (hideLabel.startsWith(":try_start_") || hideLabel.startsWith(":try_end_")) return null

        val defIndices = lines.indices.filter {
            LABEL_DEF_RE.matchEntire(lines[it].text.trim())?.groupValues?.get(1) == hideLabel
        }
        if (defIndices.size != 1) return null
        val hideIdx = defIndices[0]
        if (hideIdx <= branchIdx) return null

        // No stock path may fall through into :hide.
        var prevRealIdx = hideIdx - 1
        var prevRealTrim: String? = null
        while (prevRealIdx > branchIdx) {
            val t = lines[prevRealIdx].text.trim()
            if (!isIgnorableMeta(t) && !LABEL_DEF_RE.matches(t)) {
                prevRealTrim = t
                break
            }
            prevRealIdx--
        }
        if (prevRealTrim == null || !UNCOND_EXIT_RE.containsMatchIn(prevRealTrim)) return null

        var tailEndIdx = hideIdx + 1
        var seenReturn = false
        var lastTailReal: String? = null
        val tailLabels = mutableSetOf<String>()
        val forwardTargets = mutableSetOf<String>()
        while (tailEndIdx < lines.size) {
            val t = lines[tailEndIdx].text.trim()
            if (isIgnorableMeta(t)) {
                tailEndIdx++
                continue
            }
            if (t == ".end method") break
            val lbl = LABEL_DEF_RE.matchEntire(t)?.groupValues?.get(1)
            if (lbl != null) {
                if (lbl.startsWith(":try_start_") || lbl.startsWith(":try_end_")) {
                    if (seenReturn && lbl !in forwardTargets) break
                    return null
                }
                if (seenReturn && lbl !in forwardTargets) break
                tailLabels += lbl
                tailEndIdx++
                continue
            }
            val target = branchTargetOf(t)
            if (target != null) {
                forwardTargets += target
                lastTailReal = t
                tailEndIdx++
                continue
            }
            if (!isSafeLegacyBodyInstruction(t)) return null
            if (RETURN_OBJECT_RE.matches(t)) seenReturn = true
            lastTailReal = t
            tailEndIdx++
        }
        if (!seenReturn || lastTailReal == null || !RETURN_OBJECT_RE.matches(lastTailReal)) return null
        if (!tailLabels.containsAll(forwardTargets)) return null

        val entryStart = lines[entryLineIdx].start
        val entryEnd = lines[branchIdx].end
        val hideStart = lines[hideIdx].start
        val hideEnd = lines[tailEndIdx - 1].end
        val allRemovedLabels = tailLabels + hideLabel
        val remaining = body.substring(0, entryStart) +
            body.substring(entryEnd, hideStart) +
            body.substring(hideEnd)
        val remainingLabels = LABEL_TOKEN_RE.findAll(remaining).map { it.value }.toSet()
        if (allRemovedLabels.any { it in remainingLabels }) return null

        return remaining
    }

    private data class Entry(val body: String, val registers: Int, val entry: Int)

    private fun entry(content: String): Entry {
        val body = KeystorePatch.extractMethodBody(content, METHOD, "Settings\$NameValueCache")
        val header = body.lineSequence().first()
        require(!HEADER_FLAGS.containsMatchIn(header)) { "unsupported NameValueCache method flags" }

        val directive = REGISTER_DIRECTIVE.find(body)
            ?: error("NameValueCache register directive not found")
        val registers = directive.groupValues[2].toInt() +
            (if (directive.groupValues[1] == "locals") 4 else 0)
        require(registers in 5..65535) {
            "unsupported NameValueCache register allocation: entry needs a local"
        }
        SmaliOps.verifyRegisterEncoding(body, registers, 4)
        val entryOffset = generatorEntryOffset(body, directive.range.last + 1, "NameValueCache")
        return Entry(body, registers, entryOffset)
    }

    fun patch(content: String, update: Boolean = false): Pair<String, Boolean> {
        val parsed = entry(content)
        val body = parsed.body

        if ("KaoriosHook;" in body) {
            if (LEGACY_HOOK_RE.containsMatchIn(body)) {
                val strippedBody = stripLegacyBooleanEntryHook(body, parsed.entry)
                if (strippedBody != null && "KaoriosHook;" !in strippedBody) {
                    return patch(content.replaceFirst(body, strippedBody), update = false)
                }
            }
            // Hook dở dang hoặc lạ: không bao giờ gỡ đoán mò, kể cả khi update.
            verify(content)
            return content to false
        }

        val nl = if ("\r\n" in content) "\r\n" else "\n"
        val label = SmaliOps.uniqueLabel(LABEL, body)
        val inject = "$nl    invoke-static/range {p1 .. p3}, $HOOK$nl" +
            "    move-result-object v0$nl" +
            "    if-eqz v0, $label$nl" +
            "    return-object v0$nl$nl" +
            "    $label$nl"
        val patched = body.substring(0, parsed.entry) + inject + body.substring(parsed.entry)
        return content.replaceFirst(body, patched) to true
    }

    fun verify(content: String) {
        val parsed = entry(content)
        val body = parsed.body

        require(!LEGACY_HOOK_RE.containsMatchIn(body)) {
            "NameValueCache: legacy boolean hook ABI; restore Settings\$NameValueCache " +
                "from the matching stock ROM before applying the current String hook; " +
                "--update preserves this input"
        }

        val sequence = Regex(
            "\\A" + ENTRY_WS_OR_META +
                "invoke-static/range \\{p1 \\.\\. p3\\}, " + Regex.escape(HOOK) +
                WS_OR_META + "move-result-object v0" +
                WS_OR_META + "if-eqz v0, (?<label>:[\\w$]+)" +
                WS_OR_META + "return-object v0" +
                WS_OR_META + "\\k<label>[ \\t\\r]*(?:\\r?\\n|$)"
        ).find(body.substring(parsed.entry))
        require(sequence != null && body.split("KaoriosHook;").size - 1 == 1) {
            "NameValueCache: invalid entry hook or incomplete hook coverage"
        }
        val label = sequence!!.groups["label"]!!.value
        require(Regex("(?m)^[ \\t]*${Regex.escape(label)}[ \\t\\r]*$").findAll(body).count() == 1) {
            "NameValueCache: stock fallback label is not unique"
        }
        val stock = body.substring(parsed.entry + sequence.range.last + 1)
        require(Regex("(?m)^[ \\t]*(?:return-object|throw)\\b").containsMatchIn(stock)) {
            "unsupported NameValueCache stock fallback: no exit"
        }
    }

    /** Vị trí instruction đầu tiên sau metadata tham số và annotation. */
    private fun generatorEntryOffset(methodBody: String, directiveEnd: Int, label: String): Int {
        var offset = directiveEnd
        var annotationDepth = 0
        var position = directiveEnd

        while (position < methodBody.length) {
            val newlineAt = methodBody.indexOf('\n', position)
            val lineEnd = if (newlineAt < 0) methodBody.length else newlineAt + 1
            val stripped = methodBody.substring(position, lineEnd).trim()

            when {
                stripped.startsWith(".annotation ") || stripped.startsWith(".subannotation ") ->
                    annotationDepth++
                stripped.startsWith(".end annotation") || stripped.startsWith(".end subannotation") ->
                    annotationDepth--
                annotationDepth == 0 && stripped.isNotEmpty() &&
                    !stripped.startsWith("#") && !stripped.startsWith(".param ") &&
                    !stripped.startsWith(".end param") && !stripped.startsWith(".line ") &&
                    !stripped.startsWith(".local ") && !stripped.startsWith(".end local") &&
                    !stripped.startsWith(".restart local") && !stripped.startsWith(".prologue") &&
                    !stripped.startsWith(".epilogue") -> {
                    require(!stripped.startsWith(".")) { "$label: unsupported metadata: $stripped" }
                    require(!stripped.startsWith(":")) { "$label: unsupported entry label before hook" }
                    return offset
                }
            }
            offset = lineEnd
            position = lineEnd
        }
        error("$label stock instructions not found")
    }
}

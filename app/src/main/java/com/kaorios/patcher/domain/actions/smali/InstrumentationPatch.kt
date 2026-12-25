package com.kaorios.patcher.domain.actions.smali

/**
 * Port của `patch_instrumentation` từ `kaorios_patcher.py`.
 *
 * Chèn `KaoriosHook.initContext(Context)` ngay trước MỌI `return-object` trong hai
 * overload `Instrumentation.newApplication(...)`. Riêng overload `(Class, Context)`
 * có thể là static method — khi đó Context là `p1` thay vì `p2`.
 */
object InstrumentationPatch {

    private const val HOOK =
        "Landroid/security/kaorios/KaoriosHook;->initContext(Landroid/content/Context;)V"

    private const val METHOD_CLASS_CONTEXT =
        "newApplication(Ljava/lang/Class;Landroid/content/Context;)Landroid/app/Application;"
    private const val METHOD_CLASSLOADER_CONTEXT =
        "newApplication(Ljava/lang/ClassLoader;Ljava/lang/String;Landroid/content/Context;)Landroid/app/Application;"

    private val HOOK_RE = Regex(
        "(?m)^[ \\t]*invoke-static(?:/range)?\\s*\\{[vp]\\d+(?:\\s*\\.\\.\\s*[vp]\\d+)?\\},\\s*" +
            Regex.escape(HOOK) + "[ \\t]*(?:#[^\\r\\n]*)?[ \\t\\r]*$"
    )
    private val RETURN_RE = Regex("(?m)^[ \\t]*return-object[ \\t]+[vp]\\d+[ \\t]*(?:#[^\\r\\n]*)?[ \\t\\r]*$")
    private val ANY_RETURN_RE = Regex("(?m)^([ \\t]*)(return-object[ \\t]+[vp]\\d+[ \\t]*(?:#[^\\r\\n]*)?[ \\t\\r]*)$")
    private val ARGS_RE = Regex("\\{([^}]*)\\}")
    private val STATIC_RE = Regex("\\bstatic\\b")
    private val REGISTER_DIRECTIVE = Regex("\\.(registers|locals)\\s+(\\d+)")

    private val WRITE_DEST_OPCODE =
        "(?:move(?:-(?:object|wide|result|result-object|result-wide|exception))?(?:/(?:from16|16))?" +
            "|const(?:[/-][a-z0-9]+)*" +
            "|new-(?:instance|array)" +
            "|[isa]get(?:-[a-z0-9]+)*" +
            "|check-cast" +
            "|array-length|instance-of" +
            "|cmp[a-z-]*" +
            "|(?:add|sub|mul|div|rem|and|or|xor|shl|shr|ushr|rsub|neg|not)-[a-z0-9/-]+" +
            "|[a-z]+-to-[a-z]+)"

    private fun isRegWritten(methodBody: String, reg: String, skipLine: ((String) -> Boolean)? = null): Boolean {
        val pattern = Regex("(?m)^[ \\t]*$WRITE_DEST_OPCODE[ \\t]+${Regex.escape(reg)}(?:[ \\t]*,|(?=[ \\t]*(?:#|$)))")
        return methodBody.lineSequence().any { raw ->
            val line = SmaliOps.stripData(raw)
            if (skipLine != null && skipLine(line)) false else pattern.containsMatchIn(line)
        }
    }

    private fun findPreservedContextReg(methodBody: String, param: String): String? {
        val saveRe = Regex(
            "(?m)^[ \\t]*move-object(?:/16|/from16)?[ \\t]+(v\\d+)[ \\t]*,[ \\t]*${Regex.escape(param)}[ \\t]*$"
        )
        for (saveMatch in saveRe.findAll(methodBody)) {
            val savedReg = saveMatch.groupValues[1]
            val lineStart = methodBody.lastIndexOf('\n', saveMatch.range.first).let { if (it < 0) 0 else it + 1 }
            val lineEnd = methodBody.indexOf('\n', saveMatch.range.last).let { if (it < 0) methodBody.length else it }
            val beforeSave = methodBody.substring(0, lineStart)
            // Must execute before any stock write to the source param and never be overwritten elsewhere.
            if (isRegWritten(beforeSave, param)) continue
            val afterSave = methodBody.substring(lineEnd)
            if (isRegWritten(beforeSave, savedReg) || isRegWritten(afterSave, savedReg)) continue
            return savedReg
        }
        return null
    }

    private fun allowedContextRegs(methodBody: String, param: String): Set<String> {
        val preserved = findPreservedContextReg(methodBody, param)
        return if (isRegWritten(methodBody, param)) {
            setOfNotNull(preserved)
        } else {
            buildSet {
                add(param)
                if (preserved != null) add(preserved)
            }
        }
    }

    private fun resolveContextSlot(methodHeader: String, methodName: String, param: String): Int {
        val isStatic = "Class;" in methodName && STATIC_RE.containsMatchIn(methodHeader)
        return when {
            isStatic -> 1
            "Class;" in methodName -> 2
            else -> 3
        }.also { expected ->
            check("p$expected" == param) { "Instrumentation: unexpected context param $param for $methodHeader" }
        }
    }

    fun patch(content: String, update: Boolean = false): Pair<String, Boolean> {
        var text = content
        var changed = false

        val first = patchMethod(text, METHOD_CLASS_CONTEXT, "p2", update)
        text = first.first
        changed = changed || first.second

        val second = patchMethod(text, METHOD_CLASSLOADER_CONTEXT, "p3", update)
        text = second.first
        changed = changed || second.second

        return text to changed
    }

    private fun isMethodHooksValid(methodBody: String, param: String): Boolean {
        val returns = RETURN_RE.findAll(methodBody).toList()
        val hooks = HOOK_RE.findAll(methodBody).toList()
        if (returns.isEmpty() || returns.size != hooks.size) return false
        val allowed = allowedContextRegs(methodBody, param)
        if (allowed.isEmpty()) return false
        for (index in returns.indices) {
            val ret = returns[index]
            val hook = hooks[index]
            val args = ARGS_RE.find(hook.value)?.groupValues?.get(1)?.replace(" ", "") ?: return false
            val okArg = allowed.any { args == it || args == "$it..$it" }
            if (!okArg) return false
            if (hook.range.last + 1 > ret.range.first ||
                methodBody.substring(hook.range.last + 1, ret.range.first).isNotBlank()
            ) {
                return false
            }
        }
        return true
    }

    private fun patchMethod(text: String, methodName: String, defaultParam: String, update: Boolean): Pair<String, Boolean> {
        val nl = if ("\r\n" in text) "\r\n" else "\n"
        // Neo theo dòng `.method`: signature trần cũng nằm trong call site, ví dụ
        // newApplication(Class, Context) được gọi từ overload ClassLoader.
        val anchor = Regex("(?m)^\\.method[^\\r\\n]* " + Regex.escape(methodName) + "[ \\t\\r]*$").find(text)
            ?: error("$methodName anchor method not found in Instrumentation")
        val start = anchor.range.first
        val end = text.indexOf(".end method", start)
        require(end != -1) { "unterminated $methodName method in Instrumentation" }

        val methodBody = text.substring(start, end)
        val headerEnd = text.indexOf('\n', start)
        val header = text.substring(start, if (headerEnd < 0) text.length else headerEnd)

        val param = if ("Class;" in methodName && STATIC_RE.containsMatchIn(header)) "p1" else defaultParam

        if (HOOK_RE.containsMatchIn(methodBody)) {
            if (isMethodHooksValid(methodBody, param)) return text to false
            require(update) { "Instrumentation: initContext must directly dominate each return" }

            val strippedBody = HOOK_RE.replace(methodBody, "")
            val clean = text.substring(0, start) + strippedBody + text.substring(end)
            val patched = patchMethod(clean, methodName, param, update = false)
            return patched.first to true
        }

        val needsPreserve = isRegWritten(methodBody, param)
        var newBody = methodBody
        val contextReg: String
        val realRegNum: Int
        if (needsPreserve) {
            // Some ROM hooks (e.g. SRUtilsProxy) overwrite p1/p3 with a String before return-object.
            // Snapshot the pristine Context parameter at method entry into an untouched local.
            val (paramTypes, _) = SmaliOps.parseMethodParamTypes(header)
            val slot = resolveContextSlot(header, methodName, param)
            val normalized = SmaliOps.normalizeWithPreserved(
                body = methodBody,
                paramTypes = paramTypes,
                extraLocals = 0,
                preserveSlots = listOf(slot)
            )
            newBody = normalized.body
            val savedIdx = normalized.saved.getValue(slot)
            contextReg = "v$savedIdx"
            realRegNum = savedIdx
        } else {
            contextReg = param
            realRegNum = REGISTER_DIRECTIVE.find(methodBody)?.let { directive ->
                val isRegisters = directive.groupValues[1] == "registers"
                val count = directive.groupValues[2].toInt()
                val paramNum = param.drop(1).toInt()
                if (isRegisters) {
                    val paramCount = when {
                        "Class;" !in methodName -> 4
                        param == "p1" -> 2
                        else -> 3
                    }
                    count - paramCount + paramNum
                } else {
                    count + paramNum
                }
            } ?: 0
        }

        val matches = ANY_RETURN_RE.findAll(newBody).toList()
        require(matches.isNotEmpty()) { "return-object not found in $methodName" }

        val invoke = if (realRegNum > 15) "invoke-static/range {$contextReg .. $contextReg}, $HOOK"
        else "invoke-static {$contextReg}, $HOOK"

        for (match in matches.reversed()) {
            val indent = match.groupValues[1]
            val retLine = match.groupValues[2]
            val inject = "$indent$invoke$nl$nl$indent$retLine"
            newBody = newBody.substring(0, match.range.first) + inject + newBody.substring(match.range.last + 1)
        }
        return text.substring(0, start) + newBody + text.substring(end) to true
    }

    fun verify(content: String) {
        val body1 = KeystorePatch.extractMethodBody(content, METHOD_CLASS_CONTEXT, "Instrumentation")
        val body2 = KeystorePatch.extractMethodBody(content, METHOD_CLASSLOADER_CONTEXT, "Instrumentation")

        val returns1 = RETURN_RE.findAll(body1).count()
        val returns2 = RETURN_RE.findAll(body2).count()
        val hooks1 = HOOK_RE.findAll(body1).count()
        val hooks2 = HOOK_RE.findAll(body2).count()

        require(returns1 == 0 || hooks1 == returns1) {
            "Instrumentation: newApplication(Class,Context) expected $returns1 initContext hooks, found $hooks1"
        }
        require(returns2 == 0 || hooks2 == returns2) {
            "Instrumentation: newApplication(ClassLoader,String,Context) expected $returns2 initContext hooks, found $hooks2"
        }
        require(hooks1 != 0 || hooks2 != 0) {
            "Instrumentation: KaoriosHook initContext hook not found in either newApplication method"
        }

        val classAnchor = Regex("(?m)^\\.method[^\\r\\n]* " + Regex.escape(METHOD_CLASS_CONTEXT) + "[ \\t\\r]*$")
            .find(content) ?: error("$METHOD_CLASS_CONTEXT anchor method not found in Instrumentation")
        val classHeaderEnd = content.indexOf('\n', classAnchor.range.first)
        val classHeader = content.substring(
            classAnchor.range.first,
            if (classHeaderEnd < 0) content.length else classHeaderEnd
        )
        val classContext = if (STATIC_RE.containsMatchIn(classHeader)) "p1" else "p2"

        for ((body, contextParam) in listOf(body1 to classContext, body2 to "p3")) {
            val allowed = allowedContextRegs(body, contextParam)
            require(allowed.isNotEmpty()) {
                "Instrumentation: Context parameter $contextParam was overwritten without an entry snapshot"
            }
            val regAlt = allowed.joinToString("|") { Regex.escape(it) }
            for (ret in RETURN_RE.findAll(body)) {
                val preceding = body.substring(0, ret.range.first)
                val hook = Regex(
                    "(?m)^[ \\t]*invoke-static(?:/range)?\\s*\\{(?:$regAlt)(?:\\s*\\.\\.\\s*(?:$regAlt))?\\},\\s*" +
                        Regex.escape(HOOK) + "[ \\t]*(?:#[^\\r\\n]*)?[ \\t\\r]*\\s*\\z"
                ).find(preceding)
                require(hook != null) {
                    "Instrumentation: initContext must directly dominate each return with the preserved Context register ($allowed)"
                }
            }
        }
    }
}

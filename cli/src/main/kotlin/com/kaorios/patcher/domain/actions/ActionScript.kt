package com.kaorios.patcher.domain.actions

/** Pure-JVM ActionScript / ScriptOp shim for :cli matching :app scripts verbatim. */
interface ActionScript {
    val id: String
    val displayName: String
    val workingDirName: String
    val operations: List<ScriptOp>
}

data class ScriptOp(
    val key: String,
    val classDescriptor: String,
    val methodSignature: String,
    val checkBannedWords: Boolean,
    val methodAnchorLineContains: String? = null,
    val optional: Boolean = false,
    val patchMode: PatchMode = PatchMode.ORIGINAL,
    val fileTransform: ((String) -> String)? = null,
    val transform: (SmaliEngine.MutableMethod) -> Unit = {}
)

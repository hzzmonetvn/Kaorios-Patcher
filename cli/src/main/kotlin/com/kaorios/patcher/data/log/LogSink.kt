package com.kaorios.patcher.data.log

/** Pure-JVM LogSink shim for :cli matching the :app surface used by shared patchers. */
object LogSink {
    @Volatile var verbose: Boolean = false

    fun i(tag: String, msg: String) = System.err.println("[$tag] $msg")
    fun detail(tag: String, msg: String) {
        if (verbose) System.err.println("[$tag]   · $msg")
    }
    fun d(tag: String, msg: String) {
        if (verbose) System.err.println("[$tag/D] $msg")
    }
    fun w(tag: String, msg: String, t: Throwable? = null) {
        System.err.println("[$tag/W] $msg")
        if (t != null && verbose) t.printStackTrace(System.err)
    }
    fun e(tag: String, msg: String, t: Throwable? = null) {
        System.err.println("[$tag/E] $msg")
        if (t != null) t.printStackTrace(System.err)
    }
}

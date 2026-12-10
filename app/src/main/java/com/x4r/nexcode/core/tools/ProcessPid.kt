package com.x4r.nexcode.core.tools

/**
 * PID of a [Process], or null when it cannot be determined.
 *
 * 0.9.9: the compile-time android.jar only exposes the Java 8 subset of
 * `java.lang.Process` — `pid()`, `toHandle()`, `info()`, `children()`,
 * `descendants()`, `onExit()` and the whole `java.lang.ProcessHandle` class
 * are absent from `platforms/android-36/android.jar` (verified by reading
 * the jar's class files directly; `javap -classpath` misleadingly shows the
 * host JDK's methods instead). They cannot be called directly, even though
 * the runtime libcore on API 26+ implements `pid()`. So resolve it
 * reflectively: the public `pid()` method first (works at runtime on device
 * and on the JVM test host), the private `pid` field of the process
 * implementation (the 0.9.3.1 approach) as fallback. Never throws.
 */
internal fun pidOfProcess(process: Process): Int? = runCatching {
    try {
        (Process::class.java.getMethod("pid").invoke(process) as? Number)?.toInt()
    } catch (_: NoSuchMethodException) {
        val field = process.javaClass.getDeclaredField("pid").apply { isAccessible = true }
        (field.get(process) as? Number)?.toInt()
    }
}.getOrNull()

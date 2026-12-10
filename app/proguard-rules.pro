# NEXCODE Studio 0.9.9 — R8 / ProGuard rules (H-02).
#
# Release builds run with isMinifyEnabled + isShrinkResources. The rules
# below keep alive exactly the code that is reached by name/reflection
# instead of by a static call graph. Everything else may be renamed, shrunk
# or removed. Validate every release with a real build + jadx on the APK
# (docs/BUILD_GUIDE.md) — a missing -keep here is a runtime crash, not a
# compile error.
#
# The Android framework classes reached by reflection need NO rule here:
# R8 never obfuscates boot-classpath classes (android.system.Os, reached via
# Os::class.java.getMethod in NexcodeUserService, and java.lang.ProcessImpl,
# whose "pid" field is read reflectively for spawnDetached). Only app classes
# need keeps.

# --- Shizuku user service (F-05 / C-02) -------------------------------------
# The Shizuku server instantiates NexcodeUserService reflectively (both the
# implicit no-arg constructor for Shizuku v12 and the Context constructor
# for v13) and talks to it through the Binder wire protocol. The class is
# also annotated @Keep; this rule is the second line of defence so a
# missing annotation can never strip the privileged service.
-keep class com.x4r.nexcode.feature.shizuku.NexcodeUserService {
    <init>(...);
    *;
}

# --- Hand-written Binder Stub / Proxy (AGP 9.5.0 removed AIDL) -------------
# INexcodeService.kt hand-writes the exact AIDL wire protocol (descriptor
# "com.x4r.nexcode.INexcodeService", transaction codes destroy = 16777114,
# exit = 1, exec = 2, ... cancelCommand = 16). Renaming or stripping Stub /
# Proxy breaks the wire protocol: do NOT renumber, remove or rename these.
# The Stub is abstract with onTransact dispatching on the codes; the Proxy
# is used by the app side via Stub.asInterface(binder).
-keep class com.x4r.nexcode.INexcodeService$Stub {
    <init>(...);
    *;
}
-keep class com.x4r.nexcode.INexcodeService$Proxy {
    <init>(...);
    *;
}
-keep class com.x4r.nexcode.INexcodeService {
    *;
}

# --- JNI PTY bridge ---------------------------------------------------------
# feature/terminal/Pty.kt declares native methods (nativeStart, nativeResize,
# nativeWaitFor, nativeForegroundGroup) resolved by class + method name from
# libnexcode_pty.so. Renaming the class or its methods breaks the terminal.
-keep class com.x4r.nexcode.feature.terminal.Pty {
    <init>(...);
    native <methods>;
    *;
}

# --- Serialization / reflection safety net ----------------------------------
# No serialization library is used; no data class is reached by reflection.
# If one is ever added, keep it explicitly here instead of with a wildcard.

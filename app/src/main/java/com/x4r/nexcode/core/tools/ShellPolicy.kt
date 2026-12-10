// Adapted from AndroidHarness 4.1 (MIT, Copyright (c) 2026 Sanuu7) — tools/ShellPolicy.kt
// Adaptations for NEXCODE: TMP_ROOT is a local constant (was LinuxEnvironmentManager.TMP_ROOT);
// the kotlinx-serialization JSON helper commandOf() was dropped (NEXCODE has no kotlinx-serialization);
// the dead grant mechanism (grantKey/isGranted/isShellTool) was removed in 0.9.9 (H-08);
// signature() is kept because the ported test suite asserts on it.
// Workspace model is a java.io.File root (staging dir) instead of WorkspaceFs.
//
// SECURITY DESIGN (0.9.9):
// This is a static preflight guard, NOT a shell parser and NOT an OS sandbox. It checks known
// command/path patterns, canonicalizes paths, blocks several unsupported expansion forms, and
// rejects unrecognized environment variables. Shell syntax, arbitrary scripts, races between
// validation and execution, and command-specific behavior cannot be exhaustively modeled here.
// Android's per-UID sandbox remains the actual security boundary; do not describe this helper as
// containing hostile code or as preventing every possible write outside a project.
//
// What changed in 0.9.9 (see docs/audit-0.9.9/02-terminal-shell-shizuku.md):
// - C-01: inline interpreter code (sh/bash/python/node -c/-e, php -r, perl -E, node
//   --eval, ...) is PROHIBITED in the policed path, in every flag spelling (separate,
//   attached, bundled, long form), and so is piping a program into an interpreter
//   (echo ... | sh). The code argument is never inspected: it cannot be validated
//   reliably (quoting, nesting, dynamic construction), so the whole invocation is
//   refused and the user runs a reviewed workspace script instead. The prohibition is
//   decided by a small per-interpreter option parser, not by more regex.
// - H-06: when the policed path runs a workspace script (sh script.sh, python3 app.py,
//   ./deploy.sh, sh < script.sh), the script's CONTENT is scanned with the same rules
//   before execution (256 KiB per file, 1 MiB total per command, nesting depth 2). The
//   scan runs in "script mode": control flow, brace expansion, script-local variables
//   and variable cd targets are expected in a script body and are not rejected; the
//   dangerous constructs (recursive delete of /, piping a download into a shell, writes
//   outside the workspace, nested inline code) still are. A script whose path is a
//   static literal but does not exist yet is refused (a script created by an earlier
//   command in the same line is therefore refused too — the policy cannot see it yet);
//   paths that cannot be resolved statically (variables, stdin) are a documented
//   residual gap, as is any TOCTOU between validation and execution.
// - H-07: denyReason() accepts deniedRoots/allowedRoots: canonical infrastructure
//   directories (linux/, android-sdk/, shared_prefs/, ...) the terminal must never
//   touch even though they sit below the filesDir workspace root. Helpers
//   infraDeniedRoots()/linuxTerminalDeniedRoots() build the lists; the call site in
//   NexcodeViewModel.sendTerminalInput() supplies them (patch spec in the 0.9.9 report).
// - M-14: the policy is INDICATIVE ONLY for the Pocket Linux (proot) terminal: it
//   validates the guest->host rewritten text, but the guest executes the original text
//   and proot — not this policy — is the boundary there. Never present the Linux
//   terminal policy as containment.

package com.x4r.nexcode.core.tools

import java.io.File

/**
 * Best-effort command preflight only; it is not a sandbox and must never be
 * used as the sole authorization boundary for privileged execution.
 * There is no "always allow" grant mechanism anymore (H-08, 0.9.9).
 */
object ShellPolicy {

    /** Scratch root for shell-tier staging (was LinuxEnvironmentManager.TMP_ROOT in the harness). */
    const val TMP_ROOT = "/data/local/tmp/nexcode"

    /**
     * [skillFolders] are installed skill and plugin folders outside the workspace. A command may read and run
     * what is inside them (cat, ls, grep, cp out of them, python3 script.py) but never change it.
     *
     * @param deniedRoots infrastructure directories below [workspaceRoot] that the
     *  command must never touch (H-07), e.g. the Pocket Linux prefix or the SDK.
     *  A path inside one of them is denied even though it is inside the workspace.
     * @param allowedRoots carve-outs inside [deniedRoots] that stay reachable, e.g.
     *  a Pocket Linux session's own staging directory inside linux-workspaces/.
     */
    fun denyReason(
        command: String,
        workspaceRoot: File? = null,
        cwd: File? = null,
        skillFolders: Collection<File> = emptyList(),
        deniedRoots: Collection<File> = emptyList(),
        allowedRoots: Collection<File> = emptyList(),
    ): String? =
        deny(command, workspaceRoot, cwd, SkillFolders(skillFolders), DeniedRoots(deniedRoots, allowedRoots), 0, ScriptScanBudget())

    private fun deny(
        command: String,
        workspaceRoot: File?,
        cwd: File?,
        skill: SkillFolders,
        denied: DeniedRoots,
        scriptDepth: Int,
        scanBudget: ScriptScanBudget,
    ): String? {
        val cmd = command.trim()
        if (cmd.isEmpty()) return null

        // 1. Dangerous system-level commands. In script mode the check runs on
        // text with quoted strings and comments blanked, so a comment or a
        // string literal that merely MENTIONS a dangerous command does not block
        // the whole script; real invocations are still caught by the token and
        // path checks below.
        val dangerText = if (scriptDepth > 0) blankQuotedAndComments(cmd) else cmd
        if (isRmRoot(dangerText)) {
            return "Blocked: recursive delete of the filesystem root is never allowed."
        }
        if (PIPE_TO_SHELL.containsMatchIn(dangerText)) {
            return "Blocked: piping a download straight into a shell is never allowed."
        }
        if (MKFS.containsMatchIn(dangerText)) {
            return "Blocked: formatting a block device is never allowed."
        }
        if (DD_DEV.containsMatchIn(dangerText)) {
            return "Blocked: writing directly to a block device is never allowed."
        }
        if (FORK_BOMB.containsMatchIn(dangerText)) {
            return "Blocked: fork bomb is never allowed."
        }
        if (CHMOD_ROOT.containsMatchIn(dangerText)) {
            return "Blocked: chmod 777 of the filesystem root is never allowed."
        }

        val effectiveCwd = cwd ?: workspaceRoot
        if (workspaceRoot == null) {
            return "Blocked: workspace root is required for command preflight validation."
        }
        val rootCanonical = runCatching { workspaceRoot.canonicalPath }.getOrNull()
            ?: return "Blocked: workspace root cannot be canonicalized safely."
        if (rootCanonical in UNSAFE_WORKSPACE_ROOTS) {
            return "Blocked: workspace root is too broad to be used as a command boundary: $rootCanonical"
        }
        if (denied.isDenied(rootCanonical)) {
            return "Blocked: workspace root is inside a denied infrastructure directory: $rootCanonical"
        }
        val cwdCanonical = effectiveCwd?.let { runCatching { it.canonicalPath }.getOrNull() }
            ?: return "Blocked: working directory cannot be canonicalized safely."
        if (denied.isDenied(cwdCanonical)) {
            return "Blocked: working directory is inside a denied infrastructure directory: $cwdCanonical"
        }
        if (!isWithin(cwdCanonical, rootCanonical) && !isAllowedWritePath(cwdCanonical)) {
            return "Blocked: working directory is outside the workspace and approved scratch roots: $cwdCanonical"
        }

        // Check raw command
        val rawCheck = checkSandbox(cmd, workspaceRoot, effectiveCwd, skill, denied, scriptDepth, scanBudget)
        if (rawCheck != null) return rawCheck

        // Check expanded command ($PWD, ${PWD}, $HOME, variable assignments, $'\x2e\x2e', $(pwd), etc.)
        // In script mode brace expansion and script-local variables are normal
        // shell, not an escape attempt; the token/path checks above still bound
        // every path the script touches, and subshells are still recursed into.
        if (scriptDepth == 0 && BRACE_EXPANSION_REGEX.containsMatchIn(cmd)) {
            return "Blocked: shell brace expansion cannot be validated safely."
        }
        val expanded = expandVariables(cmd, workspaceRoot, effectiveCwd)
        if (scriptDepth == 0 && UNRESOLVED_VARIABLE_REGEX.containsMatchIn(expanded)) {
            return "Blocked: command contains an environment variable that cannot be resolved safely."
        }
        if (scriptDepth == 0 && UNSUPPORTED_EXPANSION_REGEX.containsMatchIn(expanded)) {
            return "Blocked: unsupported shell expansion cannot be validated safely."
        }
        if (expanded != cmd) {
            val expandedCheck = checkSandbox(expanded, workspaceRoot, effectiveCwd, skill, denied, scriptDepth, scanBudget)
            if (expandedCheck != null) return expandedCheck
        }

        return null
    }

    private fun checkSandbox(
        cmd: String,
        workspaceRoot: File?,
        cwd: File?,
        skill: SkillFolders,
        denied: DeniedRoots,
        scriptDepth: Int,
        scanBudget: ScriptScanBudget,
    ): String? {
        // 2. Recursively check command substitutions $(...) and `...`
        val subshellMatch = extractSubshells(cmd)
        for (subcmd in subshellMatch) {
            val subDeny = deny(subcmd, workspaceRoot, cwd, skill, denied, scriptDepth, scanBudget)
            if (subDeny != null) {
                return subDeny
            }
        }

        // 3. Check variable assignments (e.g. D="/storage/emulated/0/Download", X=../escape)
        val varAssignments = extractVariableAssignments(cmd)
        for ((name, value) in varAssignments) {
            val trimmedVal = value.trim('\'', '"', ' ')
            if (trimmedVal.isNotEmpty()) {
                // In script mode a value with whitespace is prose (an error
                // message, a usage string), not a path: skip it.
                if (scriptDepth > 0 && trimmedVal.any { it.isWhitespace() }) continue
                val pathDeny = checkSinglePath(
                    trimmedVal, workspaceRoot, cwd,
                    isSymlink = false, isRedirection = false, skill = skill, denied = denied,
                )
                if (pathDeny != null) {
                    return "Blocked: variable $name contains out-of-workspace path: $trimmedVal"
                }
            }
        }

        // 4. Check directory changes. Only a standalone explicit `cd` is
        // supported; pushd/popd and shell-state mutations are rejected.
        val directoryChanges = DIRECTORY_CHANGE_REGEX.findAll(cmd)
        for (m in directoryChanges) {
            val operation = m.groupValues[1]
            val target = m.groupValues[2].trim('\'', '"', ' ')
            // In script mode a variable cd target cannot be resolved statically;
            // the shell resolves it at runtime. Skip it (documented residual gap).
            if (scriptDepth > 0 && target.contains('$')) continue
            if (operation != "cd" || target.isEmpty() || target.startsWith("~") ||
                target.contains('$') || target.any { it in "*?[]" } ||
                target == "-" || target.startsWith("-") || target.startsWith("+")) {
                return "Blocked: directory changes require an explicit path inside the workspace."
            }
            val pathDeny = checkSinglePath(
                target, workspaceRoot, cwd,
                isSymlink = false, isRedirection = false,
                allowSystemPaths = false, denied = denied,
            )
            if (pathDeny != null) {
                return "Blocked: directory change is outside the workspace: $target"
            }
        }

        // 5. Check all tokens, commands, arguments, and explicit redirections
        val tokens = extractTokens(cmd)
        val tokenCheck = checkCommandTokens(tokens, workspaceRoot, cwd, skill, denied, scriptDepth, scanBudget)
        if (tokenCheck != null) return tokenCheck

        // 6. Full-text scan for relative traversals (../ or /..)
        if (TRAVERSAL_REGEX.containsMatchIn(cmd)) {
            val traversalMatches = TRAVERSAL_TOKEN_REGEX.findAll(cmd)
            for (m in traversalMatches) {
                val t = m.value.trim('\'', '"', '`', '(', ')', '{', '}', ';', '&', '|')
                val check = checkRelativePath(t, workspaceRoot, cwd, isSymlink = false, isRedirection = false, denied = denied)
                if (check != null) return check
            }
        }

        return null
    }

    private fun checkCommandTokens(
        tokens: List<String>,
        workspaceRoot: File?,
        cwd: File?,
        skill: SkillFolders,
        denied: DeniedRoots,
        scriptDepth: Int,
        scanBudget: ScriptScanBudget,
    ): String? {
        val separators = setOf(";", "&&", "||", "|", "&")
        if (tokens.firstOrNull()?.let { it in separators } == true ||
            tokens.lastOrNull()?.let { it in setOf("&&", "||", "|", "&") } == true
        ) {
            return "Blocked: incomplete shell command cannot be validated safely."
        }
        val subCommands = mutableListOf<List<String>>()
        val precededByPipe = mutableListOf<Boolean>()
        var cur = mutableListOf<String>()
        var lastWasPipe = false
        for (t in tokens) {
            if (t == ";" || t == "&&" || t == "||" || t == "|" || t == "&") {
                if (cur.isNotEmpty()) {
                    subCommands += cur
                    precededByPipe += lastWasPipe
                    cur = mutableListOf()
                }
                lastWasPipe = (t == "|")
            } else {
                cur += t
            }
        }
        if (cur.isNotEmpty()) {
            subCommands += cur
            precededByPipe += lastWasPipe
        }
        val hasDirectoryChange = subCommands.any { sub ->
            sub.firstOrNull { token -> !isRedirectionOp(token) && !token.contains("=") }
                ?.substringAfterLast('/') == "cd"
        }
        if (hasDirectoryChange && subCommands.size > 1 && scriptDepth == 0) {
            return "Blocked: cd cannot be combined with other commands; run it as a separate terminal command."
        }

        for ((index, sub) in subCommands.withIndex()) {
            // C-01: a program piped into an interpreter is inline code arriving
            // through stdin, which no flag spelling can reveal. Refuse it the
            // same way as -c/-e.
            if (precededByPipe[index]) {
                val (pipedName, _) = commandName(sub)
                if (pipedName in INLINE_CODE_INTERPRETERS) {
                    return "Blocked: piping a program into an interpreter cannot be safely inspected; run a reviewed workspace script instead."
                }
            }
            val isSymlinkCmd = isSymlinkCreation(sub)
            if (isSymlinkCmd && !isScratchOnlySymlink(sub, cwd)) {
                return "Blocked: symlink creation is allowed only when both target and link stay inside one approved scratch root."
            }
            val check = checkSubCommand(sub, workspaceRoot, cwd, isSymlinkCmd, skill, denied, scriptDepth, scanBudget)
            if (check != null) return check
        }
        return null
    }

    /** First command name of a subcommand (after assignments/redirections), with its index. */
    private fun commandName(sub: List<String>): Pair<String?, Int> {
        for (i in sub.indices) {
            val t = sub[i]
            if (isRedirectionOp(t)) continue
            if (i > 0 && isRedirectionOp(sub[i - 1])) continue
            if (t.contains("=") && !t.startsWith("=") && !t.startsWith("-")) continue
            return t.substringAfterLast('/') to i
        }
        return null to -1
    }

    private fun checkSubCommand(
        sub: List<String>,
        workspaceRoot: File?,
        cwd: File?,
        isSymlinkCmd: Boolean,
        skill: SkillFolders,
        denied: DeniedRoots,
        scriptDepth: Int,
        scanBudget: ScriptScanBudget,
    ): String? {
        val (cmdName, cmdIndex) = commandName(sub)

        // In script mode a line of bare assignments (export FOO=... / FOO=...)
        // is ordinary shell; the assignment values were already checked in
        // checkSandbox step 3.
        if (cmdName == null) return if (scriptDepth > 0) null else "Blocked: command could not be identified safely."
        if (cmdName == "cd" && cmdIndex != 0 && scriptDepth == 0) {
            return "Blocked: cd cannot be prefixed by assignments or command wrappers."
        }
        if (cmdName in SHELL_CONTROL_OR_WRAPPER_COMMANDS && scriptDepth == 0) {
            return "Blocked: shell control/wrapper command cannot be validated safely: $cmdName"
        }
        // 0.9.9 (coordenador, segunda auditoria R-2): inside a scanned script
        // (scriptDepth > 0) the wrapper block above does not apply, so eval /
        // source / . must be inspected here instead of passing silently.
        // `eval 'rm -rf /'` and `source ./evil.sh` used to escape the H-06
        // scan entirely; both are now resolved against the same rules.
        if (scriptDepth > 0 && cmdName == "eval") {
            val args = sub.subList(cmdIndex + 1, sub.size)
            if (args.isEmpty()) return null // bare eval is a no-op
            if (args.any { '$' in it || '`' in it }) {
                return "Blocked: eval with dynamic content cannot be safely inspected; run a reviewed workspace script instead."
            }
            // Depth cap: each eval level strips one token, so a long run of
            // `eval eval …` would otherwise recurse once per token.
            if (scriptDepth >= MAX_SCRIPT_SCAN_DEPTH) {
                return "Blocked: nested script inspection depth exceeded; run the script directly instead."
            }
            return deny(args.joinToString(" "), workspaceRoot, cwd, skill, denied, scriptDepth + 1, scanBudget)
        }
        if (scriptDepth > 0 && (cmdName == "source" || cmdName == ".")) {
            val target = sub.drop(cmdIndex + 1).firstOrNull { !it.startsWith("-") }
                ?: return null // bare source is a no-op
            if (scriptDepth >= MAX_SCRIPT_SCAN_DEPTH) {
                return "Blocked: nested script inspection depth exceeded; run the script directly instead."
            }
            // scanScriptFile needs a non-null root; without one the
            // containment checks elsewhere already fail closed.
            val root = workspaceRoot ?: return null
            return scanScriptFile(ScriptCandidate(target, required = true), root, cwd, skill, denied, scriptDepth, scanBudget)
        }
        if (cmdName == "find" && sub.any { it in FIND_ACTIONS }) {
            return "Blocked: find actions that execute or modify files are not supported by command preflight."
        }
        if (cmdName == "tar" && sub.any { token ->
                token.startsWith("-") && !token.startsWith("--") && token.contains('f') && token.substringAfter('f').isNotEmpty()
            }
        ) {
            return "Blocked: attached tar archive paths are not supported; pass the archive path as a separate argument."
        }
        // C-01: inline interpreter code is prohibited in the policed path, in
        // every flag spelling. Decided by a per-interpreter option parser (see
        // parseInterpreterArgs), not by matching the literal token "-c".
        val interpreterArgs = if (cmdName in INLINE_CODE_INTERPRETERS) parseInterpreterArgs(sub, cmdIndex, cmdName) else null
        if (interpreterArgs?.hasInlineCode == true) {
            return "Blocked: inline interpreter code cannot be safely inspected; run a reviewed workspace script instead."
        }
        if (cmdName == "awk" && sub.any { Regex("\\bsystem\\s*\\(").containsMatchIn(it) }) {
            return "Blocked: awk system() execution cannot be safely inspected."
        }

        // H-06: scan the content of any workspace script this command would run.
        val scriptDenial = scanScripts(sub, cmdIndex, cmdName, interpreterArgs, workspaceRoot, cwd, skill, denied, scriptDepth, scanBudget)
        if (scriptDenial != null) return scriptDenial

        val directoryOptions = DIRECTORY_OPTIONS[cmdName].orEmpty()
        for (targetIndex in optionDestinationIndexes(sub, cmdIndex, directoryOptions)) {
            val target = sub.getOrNull(targetIndex) ?: continue
            val path = optionValue(target) ?: target
            val optionCheck = checkSinglePath(
                path, workspaceRoot, cwd, isSymlinkCmd,
                isRedirection = true, allowSystemPaths = false, denied = denied,
            )
            if (optionCheck != null) return optionCheck
        }

        val isTextOut = cmdName == "echo" || cmdName == "printf"
        val writeTargets = writeTargets(cmdName, sub, cmdIndex)
        for (targetIndex in writeTargets) {
            val target = sub.getOrNull(targetIndex) ?: continue
            val path = target.substringAfter('=', target)
            val writeCheck = checkSinglePath(
                path, workspaceRoot, cwd, isSymlinkCmd,
                isRedirection = true, allowSystemPaths = false, denied = denied,
            )
            if (writeCheck != null) return writeCheck
        }
        val isSearch = cmdName == "grep" || cmdName == "egrep" || cmdName == "fgrep" || cmdName == "rg"
        val isStreamEdit = cmdName == "sed" || cmdName == "awk"

        var patternSeen = false
        val argSkill = skillAccess(cmdName, cmdIndex, sub, skill)

        for (i in sub.indices) {
            val token = sub[i]
            val isRedirection = i > 0 && isRedirectionOp(sub[i - 1])
            if (isRedirectionOp(token)) continue

            // --target-directory=/skill and -C/skill carry a path inside the option. Pointing one into a skill
            // folder is only fine for a command that reads it.
            if (!skill.isEmpty && argSkill(i) === SkillFolders.NONE) {
                val value = optionValue(token)
                if (value != null && value.startsWith("/")) {
                    val canonicalValue = runCatching { File(value).canonicalPath }.getOrNull()
                        ?: return "Blocked: could not canonicalize option path safely: $value"
                    if (skill.contains(canonicalValue)) {
                        return "Blocked: accessing path outside workspace is not allowed: $value"
                    }
                }
            }

            if (isRedirection) {
                val check = checkSinglePath(
                    token, workspaceRoot, cwd, isSymlinkCmd,
                    isRedirection = true, allowSystemPaths = false, denied = denied,
                )
                if (check != null) return check
                continue
            }

            if (i == cmdIndex) {
                val check = checkSinglePath(token, workspaceRoot, cwd, isSymlinkCmd, isRedirection = false, skill = skill, denied = denied, isCommand = true)
                if (check != null) return check
                continue
            }

            if (isTextOut) {
                // Arguments to echo/printf are literal text strings
                continue
            }

            if (isSearch) {
                if (token.startsWith("-")) continue
                if (!patternSeen) {
                    patternSeen = true
                    continue // First non-option is search pattern/regex
                }
                val check = checkSinglePath(token, workspaceRoot, cwd, isSymlinkCmd, isRedirection = false, skill = argSkill(i), denied = denied)
                if (check != null) return check
                continue
            }

            if (isStreamEdit) {
                if (token.startsWith("-")) continue
                if (!patternSeen) {
                    patternSeen = true
                    continue // First non-option is script/program
                }
                val check = checkSinglePath(token, workspaceRoot, cwd, isSymlinkCmd, isRedirection = false, denied = denied)
                if (check != null) return check
                continue
            }

            if (token.startsWith("-")) continue

            val check = checkSinglePath(token, workspaceRoot, cwd, isSymlinkCmd, isRedirection = false, skill = argSkill(i), denied = denied)
            if (check != null) return check
        }

        return null
    }

    /** The path glued to an option, as in --target-directory=/x or -C/x; null for anything else. */
    private fun optionValue(token: String): String? = when {
        token.startsWith("--") && '=' in token -> token.substringAfter('=').trim('\'', '"')
        token.length > 2 && token[0] == '-' && token[1].isLetter() && token[2] == '/' -> token.substring(2).trim('\'', '"')
        else -> null
    }

    /** Which argument positions of this command may point into a skill folder: only ones that read or run it. */
    private fun skillAccess(cmdName: String?, cmdIndex: Int, sub: List<String>, skill: SkillFolders): (Int) -> SkillFolders {
        if (skill.isEmpty || cmdName == null || cmdName !in SKILL_READERS) return { SkillFolders.NONE }
        if (cmdName == "find" && sub.any { it in FIND_ACTIONS }) return { SkillFolders.NONE }
        if (cmdName == "cp") {
            if (sub.any { it == "-t" || it.startsWith("--target-directory") || (it.startsWith("-") && !it.startsWith("--") && 't' in it) }) return { SkillFolders.NONE }
            // The last operand of cp is where it writes.
            val operands = sub.indices.filter { it > cmdIndex && !sub[it].startsWith("-") && !isRedirectionOp(sub[it]) && !isRedirectionOp(sub[it - 1]) }
            val destination = operands.lastOrNull()
            return { i -> if (i == destination) SkillFolders.NONE else skill }
        }
        return { skill }
    }

    private fun checkSinglePath(
        token: String,
        workspaceRoot: File?,
        cwd: File?,
        isSymlink: Boolean,
        isRedirection: Boolean,
        skill: SkillFolders = SkillFolders.NONE,
        allowSystemPaths: Boolean = true,
        denied: DeniedRoots = DeniedRoots.EMPTY,
        isCommand: Boolean = false,
    ): String? {
        val clean = token.trim('\'', '"', '`', '{', '}', '(', ')')
        if (clean.isEmpty()) return null
        if (clean.startsWith("~")) {
            return "Blocked: tilde-based home expansion cannot be validated safely: $clean"
        }
        if (isRedirection && clean.any { it in "*?[]" }) {
            return "Blocked: wildcard write targets cannot be canonicalized safely: $clean"
        }
        if (clean.startsWith("/")) {
            return checkAbsolutePath(clean, workspaceRoot, isSymlink, isRedirection, skill, allowSystemPaths, denied, isCommand)
        }
        // Directory changes and writes must always resolve against the active
        // workspace. Checking only explicit ../ tokens is insufficient when
        // cwd itself is outside the workspace or is changed by shell state.
        if (isRedirection || !allowSystemPaths) {
            if (workspaceRoot == null) {
                return "Blocked: workspace root is required to validate this path: $clean"
            }
            return checkRelativePath(clean, workspaceRoot, cwd, isSymlink, isRedirection, denied)
        }
        // Resolve every relative path, not only paths containing literal `..`.
        // This also detects existing symlinks whose targets leave the workspace.
        return checkRelativePath(clean, workspaceRoot, cwd, isSymlink, isRedirection, denied)
    }

    private fun checkAbsolutePath(
        path: String,
        workspaceRoot: File?,
        isSymlink: Boolean,
        isRedirection: Boolean,
        skill: SkillFolders = SkillFolders.NONE,
        allowSystemPaths: Boolean = true,
        denied: DeniedRoots = DeniedRoots.EMPTY,
        isCommand: Boolean = false,
    ): String? {
        val canon = runCatching { File(path).canonicalPath }.getOrNull()
            ?: return "Blocked: could not canonicalize path safely: $path"
        // H-07: infrastructure denylist wins over workspace containment.
        if (denied.isDenied(canon)) {
            return "Blocked: accessing denied infrastructure directory is not allowed: $path"
        }
        if (workspaceRoot != null) {
            val rootCanon = runCatching { workspaceRoot.canonicalPath }.getOrNull()
                ?: return "Blocked: could not canonicalize workspace root safely."
            if (canon == rootCanon || canon.startsWith("$rootCanon/")) {
                return null // In workspace
            }
        }
        // A symlink target is not a read. Never allow /tmp, /system, /proc or
        // other generally-readable roots as a link destination.
        if (isSymlink) {
            val scratchRoot = SCRATCH_ROOTS.firstOrNull { canon == it || canon.startsWith("$it/") }
            if (scratchRoot != null) return null
            return "Blocked: symlink target is outside the workspace or approved scratch roots: $path"
        }
        // Installed skills: reading and running are fine, writing is not. A symlink out of the folder
        // canonicalizes to its target, so it cannot be used to reach anything else.
        if (!isSymlink && !isRedirection && skill.contains(canon)) return null
        // System/toolchain paths may be read ONLY when no workspace root is
        // active. When a workspace is active, absolute paths outside the
        // workspace are always blocked (even if they resolve to a system
        // path like /system/etc/passwd on Android). The system-path
        // allowance exists for toolchain commands without a workspace context.
        if (isRedirection) {
            if (isAllowedWritePath(canon)) return null
            return "Blocked: redirection target is outside the workspace sandbox: $path"
        }
        // System/toolchain paths may be read ONLY when there is no workspace
        // root active, OR when this is the command itself (not a file argument).
        // Commands like /bin/echo are system binaries; file arguments like
        // /etc/passwd referenced inside a script must stay inside the workspace.
        if (allowSystemPaths && isAllowedSystemPath(canon) && (workspaceRoot == null || isCommand)) {
            return null // Allowed system/toolchain read path
        }
        return "Blocked: accessing path outside workspace is not allowed: $path"
    }

    private fun checkRelativePath(
        path: String,
        workspaceRoot: File?,
        cwd: File?,
        isSymlink: Boolean,
        isRedirection: Boolean,
        denied: DeniedRoots = DeniedRoots.EMPTY,
    ): String? {
        if (workspaceRoot != null) {
            val base = cwd ?: workspaceRoot
            val resolved = runCatching { File(base, path).canonicalFile }.getOrNull()
                ?: return "Blocked: could not canonicalize relative path safely: $path"
            // H-07: infrastructure denylist wins over workspace containment.
            if (denied.isDenied(resolved.path)) {
                return "Blocked: path is inside a denied infrastructure directory: $path"
            }
            if (isAllowedWritePath(resolved.path)) return null
            val rootPath = runCatching { workspaceRoot.canonicalPath }.getOrNull()
                ?: return "Blocked: could not canonicalize workspace root safely."
            if (!isWithin(resolved.path, rootPath)) {
                if (isSymlink) {
                    return "Blocked: symlink target is outside the workspace sandbox: $path (symlink not supported/allowed)"
                }
                if (isRedirection) {
                    return "Blocked: redirection target is outside the workspace sandbox: $path"
                }
                return "Blocked: path is outside the workspace sandbox: $path"
            }
        } else if (path == ".." || path.startsWith("..") || path.contains("/..") || path.startsWith("./..")) {
            if (isSymlink) {
                return "Blocked: symlink target is outside the workspace sandbox: $path (symlink not supported/allowed)"
            }
            return "Blocked: path is outside the workspace sandbox: $path"
        }
        return null
    }

    fun expandVariables(
        cmd: String,
        workspaceRoot: File?,
        cwd: File?,
    ): String {
        val vars = mutableMapOf<String, String>()
        val effectiveCwd = cwd ?: workspaceRoot ?: File(".")
        val cwdPath = try { effectiveCwd.canonicalPath } catch (_: Exception) { effectiveCwd.path }
        val rootPath = workspaceRoot?.let { try { it.canonicalPath } catch (_: Exception) { it.path } } ?: cwdPath
        vars["PWD"] = cwdPath
        vars["CWD"] = cwdPath
        vars["WORKSPACE"] = rootPath
        // Only used to expand $HOME for the containment checks below, which
        // care whether a path is inside the workspace, not which build's
        // deployed copy it belongs to, so the shared root is enough.
        vars["HOME"] = TMP_ROOT + "/linux/home"

        // Extract all variable assignments in the command: VAR=value
        val assignments = extractVariableAssignments(cmd)
        for ((k, v) in assignments) {
            var resolvedV = v.trim('\'', '"')
            for ((varName, varVal) in vars) {
                resolvedV = resolvedV.replace(Regex("\\$\\{${Regex.escape(varName)}\\}"), varVal)
                resolvedV = resolvedV.replace(Regex("\\$${Regex.escape(varName)}(?![A-Za-z0-9_])"), varVal)
            }
            vars[k] = resolvedV
        }

        var expanded = cmd
        // Unescape ANSI-C quotes: $'...'
        expanded = expanded.replace(ANSI_C_REGEX) { m ->
            unescapeAnsiC(m.groupValues[1])
        }

        // Replace $(pwd), `pwd`, etc.
        expanded = expanded.replace("\$(pwd)", cwdPath)
        expanded = expanded.replace("`pwd`", cwdPath)
        expanded = expanded.replace("\$(echo \$PWD)", cwdPath)
        expanded = expanded.replace("\$(echo \${PWD})", cwdPath)

        // Expand simple echo and printf subshell expressions: $(echo /etc/passwd), $(printf '...')
        expanded = expanded.replace(Regex("""\$\(\s*echo\s+['"]?([^'")\s]+)['"]?\s*\)""")) { m ->
            m.groupValues[1]
        }
        expanded = expanded.replace(Regex("""\$\(\s*printf\s+['"]?([^'")\s]+)['"]?\s*\)""")) { m ->
            m.groupValues[1]
        }
        expanded = expanded.replace(Regex("""`\s*echo\s+['"]?([^'")\s]+)['"]?\s*`""")) { m ->
            m.groupValues[1]
        }

        // Expand simple brace wrappers e.g. {../file}
        expanded = expanded.replace(Regex("""\{([^{},;\s]+)\}""")) { m ->
            m.groupValues[1]
        }

        // Replace all variables sorted by name length descending
        val sortedVars = vars.entries.sortedByDescending { it.key.length }
        for ((k, v) in sortedVars) {
            expanded = expanded.replace(Regex("\\$\\{${Regex.escape(k)}\\}"), v)
            expanded = expanded.replace(Regex("\\$${Regex.escape(k)}(?![A-Za-z0-9_])"), v)
        }

        return expanded
    }

    private fun isSymlinkCreation(tokens: List<String>): Boolean {
        if (tokens.isEmpty()) return false
        val first = tokens[0].substringAfterLast('/')
        if (first != "ln") return false
        return tokens.any { it == "-s" || it == "-sf" || it == "-fs" || it == "--symbolic" || (it.startsWith("-") && it.contains("s")) }
    }

    /**
     * True when every path a symlink command references lives inside an
     * exec-capable scratch dir. Shared storage cannot host symlinks, but the
     * scratch dirs can: linking inside them is exactly how JDK/Gradle trees
     * are wired up after extraction (Bug 4), so it stays allowed.
     */
    private fun isScratchOnlySymlink(tokens: List<String>, cwd: File?): Boolean {
        val args = tokens.drop(1).filter { !it.startsWith("-") }
        if (args.size < 2 || cwd == null) return false
        val resolved = args.map { arg ->
            runCatching { File(cwd, arg).canonicalPath }.getOrNull() ?: return false
        }
        val commonRoot = SCRATCH_ROOTS.firstOrNull { root ->
            resolved.all { path -> path == root || path.startsWith("$root/") }
        } ?: return false
        return resolved.all { it == commonRoot || it.startsWith("$commonRoot/") }
    }

    private fun isRedirectionOp(op: String): Boolean =
        op == ">" || op == ">>" || op == ">|" || op == "<" || op == "<>" ||
            op == "1>" || op == "2>" || op == "1>>" || op == "2>>" ||
            op == "&>" || op == "&>>"

    /**
     * Return argument indexes that are write destinations for common file-mutating commands.
     * Unknown/complex option forms are deliberately not guessed; command-specific validation
     * below rejects unsupported forms rather than treating destinations as read-only inputs.
     */
    private fun writeTargets(command: String?, args: List<String>, commandIndex: Int): Set<Int> {
        if (command == null) return emptySet()
        val operands = args.indices.filter { i ->
            i > commandIndex && !args[i].startsWith("-") &&
                !isRedirectionOp(args[i]) && (i == 0 || !isRedirectionOp(args[i - 1]))
        }
        return when (command) {
            "tee" -> operands.toSet()
            "touch", "mkdir", "rmdir", "rm", "unlink", "truncate", "vi", "vim", "nano", "emacs", "ed" -> operands.toSet()
            "sqlite3" -> operands.firstOrNull()?.let(::setOf) ?: emptySet()
            "zip", "jar" -> operands.firstOrNull()?.let(::setOf) ?: emptySet()
            "gzip", "bzip2", "xz" -> if (args.drop(commandIndex + 1).any { it == "-c" || it == "--stdout" }) emptySet() else operands.toSet()
            "curl" -> optionDestinationIndexes(args, commandIndex, setOf("-o", "--output"))
            "wget" -> optionDestinationIndexes(args, commandIndex, setOf("-O", "--output-document", "-P", "--directory-prefix"))
            "aria2c" -> optionDestinationIndexes(args, commandIndex, setOf("-d", "--dir", "-o", "--out"))
            "unzip", "unrar" -> optionDestinationIndexes(args, commandIndex, setOf("-d", "-o"))
            "7z", "7zz" -> args.indices.filter { args[it].startsWith("-o") && args[it].length > 2 }.toSet() +
                optionDestinationIndexes(args, commandIndex, setOf("-o"))
            "javac", "kotlinc", "aapt2" -> optionDestinationIndexes(args, commandIndex, setOf("-d", "-o"))
            "clang", "clang++", "gcc", "g++", "cc", "rustc", "go" -> optionDestinationIndexes(args, commandIndex, setOf("-o"))
            "mv" -> operands.toSet() + optionDestinationIndexes(args, commandIndex, setOf("-t", "--target-directory"))
            "cp", "install" -> (operands.lastOrNull()?.let(::setOf) ?: emptySet()) +
                optionDestinationIndexes(args, commandIndex, setOf("-t", "--target-directory"))
            "ln" -> operands.toSet()
            "dd" -> args.indices.filter { args[it].startsWith("of=") }.toSet()
            "chmod", "chown", "chgrp" -> {
                val referenceMode = args.drop(commandIndex + 1).any { it == "--reference" || it.startsWith("--reference=") }
                if (referenceMode) operands.toSet() else operands.drop(1).toSet()
            }
            "chattr", "setfacl", "setfattr", "chcon" -> operands.lastOrNull()?.let(::setOf) ?: emptySet()
            "sed" -> if (args.drop(commandIndex + 1).any { it == "-i" || it.startsWith("-i") }) operands.drop(1).toSet() else emptySet()
            "perl" -> if (args.drop(commandIndex + 1).any { it == "-i" || it.startsWith("-i") || it.startsWith("-pi") }) operands.drop(1).toSet() else emptySet()
            "sort" -> optionDestinationIndexes(args, commandIndex, setOf("-o", "--output"))
            "awk" -> if (args.drop(commandIndex + 1).any { it == "-i" || it == "inplace" || it.startsWith("-i=") }) operands.drop(1).toSet() else emptySet()
            "tar" -> {
                val flags = args.drop(commandIndex + 1)
                val extracting = flags.any { it == "-x" || it.startsWith("-x") || it == "--extract" }
                val creating = flags.any { it == "-c" || it.startsWith("-c") || it == "--create" }
                val output = if (creating) {
                    optionDestinationIndexes(args, commandIndex, setOf("-f", "--file")) +
                        args.indices.filter { i -> i > commandIndex && args[i].startsWith("-") && !args[i].startsWith("--") && 'f' in args[i].drop(1) }
                            .mapNotNull { i -> (i + 1).takeIf { it < args.size } }
                } else emptySet()
                val destination = if (extracting) optionDestinationIndexes(args, commandIndex, setOf("-C", "--directory")) else emptySet()
                output + destination
            }
            else -> emptySet()
        }
    }

    private fun optionDestinationIndexes(args: List<String>, commandIndex: Int, options: Set<String>): Set<Int> {
        val indexes = mutableSetOf<Int>()
        for (i in commandIndex + 1 until args.size) {
            val token = args[i]
            if (options.any { token == it }) {
                if (i + 1 < args.size) indexes += i + 1
            } else if (options.any { token.startsWith("$it=") }) {
                indexes += i
            } else if (options.any { option -> option.length == 2 && token.startsWith(option) && token.length > 2 && token[2] == '/' }) {
                indexes += i
            }
        }
        return indexes
    }

    private fun isWithin(path: String, root: String): Boolean = path == root || path.startsWith("$root/")

    private fun isAllowedWritePath(path: String): Boolean {
        val writableRoots = listOf(TMP_ROOT) + SCRATCH_ROOTS
        return writableRoots.any { root -> isWithin(path, root) }
    }

    private fun isAllowedSystemPath(path: String): Boolean {
        val allowedPrefixes = listOf(
            "/system",
            "/vendor",
            "/apex",
            "/bin",
            "/usr/bin",
            "/usr/lib",
            "/sbin",
            "/system_ext",
            "/odm",
            "/product",
            "/dev",
            "/proc",
            "/sys",
            "/tmp",
            "/data/local/tmp/nexcode",
            "/data/local/tmp/nexcode-scratch",
            "/data/data/com.x4r.nexcode/files/.harness-scratch",
            "/data/user/0/com.x4r.nexcode/files/.harness-scratch",
            "/data/data/com.x4r.nexcode.debug/files/.harness-scratch",
            "/data/user/0/com.x4r.nexcode.debug/files/.harness-scratch",
            "/data/data/com.x4r.nexcode/files/linux",
            "/data/user/0/com.x4r.nexcode/files/linux",
            "/data/data/com.x4r.nexcode.debug/files/linux",
            "/data/user/0/com.x4r.nexcode.debug/files/linux",
        )
        return allowedPrefixes.any { path == it || path.startsWith("$it/") }
    }

    private fun isSharedStorage(file: File): Boolean {
        val p = file.absolutePath
        return p == "/storage/emulated/0" || p.startsWith("/storage/emulated/0/") || p == "/sdcard" || p.startsWith("/sdcard/")
    }

    private fun extractSubshells(cmd: String): List<String> {
        val list = mutableListOf<String>()
        var idx = 0
        while (idx < cmd.length) {
            val start = cmd.indexOf("\$(", idx)
            if (start < 0) break
            var depth = 1
            var i = start + 2
            while (i < cmd.length && depth > 0) {
                if (cmd[i] == '(') depth++
                else if (cmd[i] == ')') depth--
                i++
            }
            if (depth == 0) {
                list += cmd.substring(start + 2, i - 1)
            }
            idx = i
        }
        val backtickRegex = Regex("`([^`]+)`")
        backtickRegex.findAll(cmd).forEach { m ->
            list += m.groupValues[1]
        }
        return list
    }

    private fun extractVariableAssignments(cmd: String): List<Pair<String, String>> {
        val list = mutableListOf<Pair<String, String>>()
        val regex = Regex("""(?:^|[\s;&|])([A-Za-z_][A-Za-z0-9_]*)=(?:"([^"]*)"|'([^']*)'|([^\s;&|]+))""")
        regex.findAll(cmd).forEach { m ->
            val name = m.groupValues[1]
            val value = when {
                m.groupValues[2].isNotEmpty() -> m.groupValues[2]
                m.groupValues[3].isNotEmpty() -> m.groupValues[3]
                else -> m.groupValues[4]
            }
            list += name to value
        }
        return list
    }

    private fun unescapeAnsiC(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) {
                val next = s[i + 1]
                when (next) {
                    'x' -> {
                        val hex = s.substring(i + 2, minOf(i + 4, s.length))
                        val code = hex.toIntOrNull(16)
                        if (code != null) {
                            sb.append(code.toChar())
                            i += 2 + hex.length
                            continue
                        }
                    }
                    '0', '1', '2', '3', '4', '5', '6', '7' -> {
                        val oct = s.substring(i + 1, minOf(i + 4, s.length)).takeWhile { it in '0'..'7' }
                        val code = oct.toIntOrNull(8)
                        if (code != null) {
                            sb.append(code.toChar())
                            i += 1 + oct.length
                            continue
                        }
                    }
                    'n' -> { sb.append('\n'); i += 2; continue }
                    'r' -> { sb.append('\r'); i += 2; continue }
                    't' -> { sb.append('\t'); i += 2; continue }
                    '\\' -> { sb.append('\\'); i += 2; continue }
                    '\'' -> { sb.append('\''); i += 2; continue }
                }
            }
            sb.append(s[i])
            i++
        }
        return sb.toString()
    }

    fun extractTokens(command: String): List<String> {
        val tokens = mutableListOf<String>()
        var i = 0
        val n = command.length
        while (i < n) {
            while (i < n && command[i].isWhitespace() && command[i] != '\n' && command[i] != '\r') i++
            if (i >= n) break
            if (command[i] == '\n' || command[i] == '\r') {
                tokens += ";"
                if (command[i] == '\r' && i + 1 < n && command[i + 1] == '\n') i += 2 else i++
                continue
            }

            val c = command[i]
            if (c in '0'..'9' && i + 1 < n && command[i + 1] == '>') {
                var op = "$c>"
                i += 2
                if (i < n && command[i] == '>') {
                    op += ">"
                    i++
                }
                tokens += op
                continue
            }
            if (c == '&' && i + 1 < n && command[i + 1] == '>') {
                var op = "&>"
                i += 2
                if (i < n && command[i] == '>') {
                    op += ">"
                    i++
                }
                tokens += op
                continue
            }
            if (c == '>' || c == '<' || c == '|' || c == '&' || c == ';') {
                var op = c.toString()
                i++
                if (i < n && (command[i] == '>' || command[i] == '&' || command[i] == '|')) {
                    op += command[i]
                    i++
                }
                tokens += op
                continue
            }

            val sb = StringBuilder()
            while (i < n && !command[i].isWhitespace() && command[i] != ';' && command[i] != '|' && command[i] != '&') {
                if (command[i] == '\'' || command[i] == '"') {
                    val quote = command[i]
                    i++
                    while (i < n && command[i] != quote) {
                        if (command[i] == '\\' && i + 1 < n) {
                            i++
                            sb.append(command[i])
                        } else {
                            sb.append(command[i])
                        }
                        i++
                    }
                    if (i < n && command[i] == quote) i++
                } else if (command[i] == '>' || command[i] == '<') {
                    break
                } else {
                    sb.append(command[i])
                    i++
                }
            }
            if (sb.isNotEmpty()) {
                tokens += sb.toString()
            }
        }
        return tokens
    }

    /** First two tokens, or the only token. Kept: the ported test suite asserts on it. */
    fun signature(command: String): String {
        val tokens = command.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return ""
        if (tokens.size == 1) return tokens[0]
        return "${tokens[0]} ${tokens[1]}"
    }

    // H-08 (0.9.9): grantKey/isGranted/isShellTool were removed. They were dead
    // privileged code — no caller, no agent executor in this build — and a
    // "remember this command" mechanism must never survive as an unused
    // foundation under a privileged path. There is no replacement: privileged
    // execution is gated per call by ShellPolicy + the C-02 server-side check.

    private fun isRmRoot(cmd: String): Boolean {
        if (!RM.containsMatchIn(cmd)) return false
        val recursive = RECURSIVE.containsMatchIn(cmd)
        val force = FORCE.containsMatchIn(cmd)
        val noPreserve = cmd.contains("--no-preserve-root")
        val rootTarget = ROOT_PATH.containsMatchIn(cmd)
        return ((recursive && force) || noPreserve) && (rootTarget || noPreserve)
    }

    private val DIRECTORY_CHANGE_REGEX = Regex("""(?:^|[;&|{}()\r\n]\s*|\b(?:then|do)\s+)(cd|pushd|popd)(?:\s+([^\s;&|]+))?""")
    private val TRAVERSAL_REGEX = Regex("""(?:\.\./|/\.\.|\b\.\.\b)""")
    private val TRAVERSAL_TOKEN_REGEX = Regex("""[^\s;&|'"]*\.\.[^\s;&|'"]*""")
    private val ANSI_C_REGEX = Regex("""\$'([^']*)'""")
    private val UNRESOLVED_VARIABLE_REGEX = Regex("""\$(?:[A-Za-z_][A-Za-z0-9_]*|\{[^}]+})""")
    private val BRACE_EXPANSION_REGEX = Regex("""(?<!\$)\{[^{}]*(?:,|\.\.)[^{}]*\}""")
    private val UNSUPPORTED_EXPANSION_REGEX = Regex("""\$\(|`|<<<|<<|<\(|>\(|\$\(\(|\{[^{}]*\}|\d?>\||\)\s*\{""")

    private val RM = Regex("""(^|[\s;&|])rm\b""")
    private val RECURSIVE = Regex("""(^|[\s])(-[a-zA-Z]*r[a-zA-Z]*|--recursive)\b""")
    private val FORCE = Regex("""(^|[\s])(-[a-zA-Z]*f[a-zA-Z]*|--force)\b""")
    private val ROOT_PATH = Regex("""(^|[\s])/(?:\*+)?(?:\s|$)""")
    private val PIPE_TO_SHELL = Regex("""\b(curl|wget)\b[\s\S]*\|\s*(ba)?sh\b""")
    private val MKFS = Regex("""(^|[\s;&|])mkfs(\.\w+)?\b""")
    private val DD_DEV = Regex("""(^|[\s;&|])dd\b[\s\S]*\bof=/dev/""")
    private val FORK_BOMB = Regex(""":\s*\(\s*\)\s*\{\s*:\s*\|\s*:\s*&\s*\}\s*;\s*:""")
    private val CHMOD_ROOT = Regex("""(^|[\s;&|])chmod\b[\s\S]*\b777\b[\s\S]*(^|[\s])/(\s|$)""")

    /**
     * Designated exec-capable scratch dir (Bug 2/3): /data/local/tmp cannot
     * hold the app-uid toolchain, so toolchains extracted by the shell go
     * here instead. This filesystem keeps POSIX exec bits and allows
     * symlinks, unlike the shared-storage workspace. The shell sandbox has
     * a deliberate carve-out for exactly this directory (and its app-private
     * mirror below); everything else outside the workspace stays blocked.
     */
    const val SCRATCH_TMP = "/data/local/tmp/nexcode-scratch"

    /** Commands that only read their arguments, or run a script they are given. cp is handled separately. */
    private val SHELL_CONTROL_OR_WRAPPER_COMMANDS = setOf(
        "if", "then", "elif", "else", "fi", "for", "while", "until", "do", "done",
        "case", "esac", "select", "function", "command", "builtin", "exec", "env",
        "nohup", "sudo", "doas", "nice", "setsid", "timeout", "time", "xargs",
        "busybox", "toybox", "rsync", "scp", "sftp", "su", "run-as", "source", "export", "unset", "set", "alias", "unalias",
        "trap", "read", "declare", "typeset", "local", "eval", ".", "pushd", "popd",
    )
    private val UNSAFE_WORKSPACE_ROOTS = setOf(
        "/", "/data", "/data/data", "/data/user/0", "/storage", "/storage/emulated/0",
        "/sdcard", "/system", "/vendor", "/apex", "/proc", "/sys", "/dev", "/etc", "/var", "/var/tmp", "/tmp", "/usr", "/root", "/home", "/mnt", "/opt", "/bin", "/sbin", "/lib", "/run"
    )
    private val DIRECTORY_OPTIONS = mapOf(
        "git" to setOf("-C", "--work-tree", "--git-dir"),
        "make" to setOf("-C"), "ninja" to setOf("-C"),
        "cmake" to setOf("-S", "-B"),
        "javac" to setOf("-d"), "kotlinc" to setOf("-d"),
        "clang" to setOf("-o"), "clang++" to setOf("-o"), "gcc" to setOf("-o"),
        "g++" to setOf("-o"), "cc" to setOf("-o"), "rustc" to setOf("-o"), "go" to setOf("-o"),
        "aapt2" to setOf("-o"), "cpio" to setOf("-D", "--directory"),
        "unrar" to setOf("-d"),
        "npm" to setOf("--prefix"), "pnpm" to setOf("--dir"), "yarn" to setOf("--cwd"),
        "gradle" to setOf("-p", "--project-dir"), "mvn" to setOf("-f"),
        "tar" to setOf("-C", "--directory"), "curl" to setOf("--output-dir"),
        "pip" to setOf("--target", "--prefix", "--root"), "pip3" to setOf("--target", "--prefix", "--root"),
    )
    private val INLINE_CODE_INTERPRETERS = setOf("sh", "bash", "dash", "zsh", "python", "python3", "node", "perl", "ruby", "php")

    /**
     * C-01: how each interpreter spells "run this code now" — and which of its
     * short flags take a value (so the rest of the bundle, or the next token,
     * is that value and not more flags). The parser walks the invocation once;
     * anything it cannot classify conservatively stops option parsing at the
     * first positional argument, which is the script file (H-06).
     *
     * - code: short flags that execute inline code (sh -c, python -c, node -e/-p,
     *   perl -e/-E, php -r/-B/-R/-E).
     * - value: short flags that consume a value (sh -o, python -W/-X/-m, node -r,
     *   perl -M/-I, php -d/-f). A value-taking flag ends flag parsing for its token.
     * - longCode: long options that execute inline code (node --eval/--print).
     * - longValue: long options that consume a separate value (not a script).
     * - longScriptValue: long options whose value IS a script that runs
     *   (bash --init-file/--rcfile, node --require/--import) — scanned by H-06.
     */
    private data class InlineCodeFlags(
        val code: Set<Char>,
        val value: Set<Char>,
        val longCode: Set<String> = emptySet(),
        val longValue: Set<String> = emptySet(),
        val longScriptValue: Set<String> = emptySet(),
    )

    private val INLINE_CODE_FLAG_TABLE: Map<String, InlineCodeFlags> = mapOf(
        "sh" to InlineCodeFlags(code = setOf('c'), value = setOf('o'), longScriptValue = setOf("--init-file", "--rcfile")),
        "bash" to InlineCodeFlags(code = setOf('c'), value = setOf('o'), longScriptValue = setOf("--init-file", "--rcfile")),
        "dash" to InlineCodeFlags(code = setOf('c'), value = setOf('o')),
        "zsh" to InlineCodeFlags(code = setOf('c'), value = setOf('o'), longScriptValue = setOf("--init-file", "--rcfile")),
        "python" to InlineCodeFlags(code = setOf('c'), value = setOf('W', 'X', 'm')),
        "python3" to InlineCodeFlags(code = setOf('c'), value = setOf('W', 'X', 'm')),
        "node" to InlineCodeFlags(
            code = setOf('e', 'p'), value = setOf('r', 'c'),
            longCode = setOf("--eval", "--print"),
            longValue = setOf("--require", "--import", "--experimental-loader"),
            longScriptValue = setOf("--require", "--import", "--experimental-loader"),
        ),
        "perl" to InlineCodeFlags(code = setOf('e', 'E'), value = setOf('M', 'I', 'x', '0')),
        "ruby" to InlineCodeFlags(code = setOf('e'), value = setOf('r', 'I', 'C', 'S', 'x', '0')),
        "php" to InlineCodeFlags(code = setOf('r', 'B', 'R', 'E'), value = setOf('d', 'f', 'F')),
    )

    /** Result of parsing one interpreter invocation (C-01 + H-06 share the walk). */
    private class InterpreterArgs(
        val hasInlineCode: Boolean,
        /** First positional argument: the script file, if any (must exist to run). */
        val script: String?,
        /** Values of --init-file/--require/...: scripts that run; scanned only when resolvable. */
        val preloads: List<String>,
    )

    /**
     * Walks the arguments of one interpreter invocation. Returns whether an
     * inline-code flag is present in ANY spelling (separate token, attached
     * code, bundled short flags, long form), plus the script file and any
     * preloaded scripts to scan. Option parsing stops at `--` or at the first
     * positional argument; everything after that belongs to the script.
     */
    private fun parseInterpreterArgs(sub: List<String>, cmdIndex: Int, cmdName: String): InterpreterArgs {
        val table = INLINE_CODE_FLAG_TABLE[cmdName] ?: return InterpreterArgs(false, null, emptyList())
        val preloads = mutableListOf<String>()
        var i = cmdIndex + 1
        while (i < sub.size) {
            val tok = sub[i]
            if (tok == "--") {
                i++
                break
            }
            if (tok.startsWith("--")) {
                val name = tok.substringBefore('=')
                val attached = tok.substringAfter('=', "")
                if (name in table.longCode) return InterpreterArgs(true, null, emptyList())
                if (name in table.longScriptValue) {
                    if (attached.isNotEmpty()) preloads += attached
                    else if (i + 1 < sub.size) {
                        preloads += sub[i + 1]
                        i++
                    }
                    i++
                    continue
                }
                if (name in table.longValue) {
                    i += 2
                    continue
                }
                i++
                continue
            }
            if (tok.startsWith("-") && tok.length > 1 && tok[1].isLetter()) {
                val bundle = tok.drop(1).takeWhile { it.isLetter() }
                var j = 0
                var skipNext = false
                while (j < bundle.length) {
                    val ch = bundle[j]
                    if (ch in table.code) return InterpreterArgs(true, null, emptyList())
                    if (ch in table.value) {
                        if (j + 1 >= bundle.length) skipNext = true
                        break
                    }
                    j++
                }
                i += if (skipNext) 2 else 1
                continue
            }
            break
        }
        // "-" alone means "read the program from stdin": no file to scan.
        val script = if (i < sub.size && sub[i] != "-") sub[i] else null
        return InterpreterArgs(false, script, preloads.take(MAX_SCRIPT_SCAN_CANDIDATES))
    }

    // ---- H-06: workspace script content scan ------------------------------

    private const val MAX_SCRIPT_SCAN_BYTES = 256 * 1024
    private const val MAX_SCRIPT_SCAN_TOTAL_BYTES = 1024 * 1024
    private const val MAX_SCRIPT_SCAN_DEPTH = 2
    private const val MAX_SCRIPT_SCAN_CANDIDATES = 4

    /** Bounds the total bytes scanned for one top-level command (nesting included). */
    private class ScriptScanBudget(var remainingBytes: Int = MAX_SCRIPT_SCAN_TOTAL_BYTES)

    /** One file a command would execute. [required] files are the script
     * itself: a static literal path that does not exist is refused, because
     * the shell would fail on it anyway and a script created by an earlier
     * command in the same line would otherwise run unscanned. [required]
     * is false for --require/--init-file values, which are module specifiers
     * more often than file paths: those are scanned only when resolvable. */
    private class ScriptCandidate(val pathText: String, val required: Boolean)

    private val SCRIPT_EXTENSIONS = setOf(
        "sh", "bash", "zsh", "ksh", "py", "pyw", "js", "mjs", "cjs", "pl", "rb", "php", "lua",
    )

    private fun scanScripts(
        sub: List<String>,
        cmdIndex: Int,
        cmdName: String?,
        interpreterArgs: InterpreterArgs?,
        workspaceRoot: File?,
        cwd: File?,
        skill: SkillFolders,
        denied: DeniedRoots,
        scriptDepth: Int,
        scanBudget: ScriptScanBudget,
    ): String? {
        if (workspaceRoot == null) return null // containment checks elsewhere already fail closed without a root
        val candidates = mutableListOf<ScriptCandidate>()
        if (interpreterArgs != null) {
            interpreterArgs.script?.let { candidates += ScriptCandidate(it, required = true) }
            interpreterArgs.preloads.forEach { candidates += ScriptCandidate(it, required = false) }
            // `sh < script.sh` / `python3 < app.py`: the program comes from a
            // redirected file, which is inspectable the same way.
            for (i in cmdIndex + 1 until sub.size - 1) {
                if (sub[i] == "<") candidates += ScriptCandidate(sub[i + 1], required = true)
            }
        } else if (cmdName != null) {
            directExecutionCandidate(sub, cmdIndex, workspaceRoot, cwd)?.let { candidates += it }
        }
        if (candidates.isEmpty()) return null
        if (scriptDepth >= MAX_SCRIPT_SCAN_DEPTH) {
            return "Blocked: nested script inspection depth exceeded; run the script directly instead."
        }
        for (candidate in candidates) {
            val denial = scanScriptFile(candidate, workspaceRoot, cwd, skill, denied, scriptDepth, scanBudget)
            if (denial != null) return denial
        }
        return null
    }

    private fun scanScriptFile(
        candidate: ScriptCandidate,
        workspaceRoot: File,
        cwd: File?,
        skill: SkillFolders,
        denied: DeniedRoots,
        scriptDepth: Int,
        scanBudget: ScriptScanBudget,
    ): String? {
        val raw = candidate.pathText
        // Dynamic paths (variables, backticks, stdin) cannot be resolved
        // statically: a documented residual gap, not a silent pass.
        if (raw == "-" || '$' in raw || '`' in raw) return null
        val file = if (File(raw).isAbsolute) File(raw) else File(cwd ?: workspaceRoot, raw)
        val canon = runCatching { file.canonicalFile }.getOrNull()
            ?: return "Blocked: could not canonicalize script path safely: $raw"
        val rootCanon = runCatching { workspaceRoot.canonicalPath }.getOrNull()
            ?: return "Blocked: could not canonicalize workspace root safely."
        // Outside the workspace this is not a workspace script: the path
        // checks elsewhere decide (system scripts are not scanned).
        if (!isWithin(canon.path, rootCanon)) return null
        if (denied.isDenied(canon.path)) {
            return "Blocked: script is inside a denied infrastructure directory: $raw"
        }
        if (!canon.isFile) {
            return if (candidate.required) "Blocked: script cannot be inspected before execution (not found): $raw" else null
        }
        if (canon.length() > MAX_SCRIPT_SCAN_BYTES) {
            return "Blocked: script is too large to inspect before execution (${canon.length()} bytes, max $MAX_SCRIPT_SCAN_BYTES): $raw"
        }
        if (scanBudget.remainingBytes < canon.length()) {
            return "Blocked: script inspection budget exceeded; run the script directly instead."
        }
        scanBudget.remainingBytes -= canon.length().toInt()
        val content = runCatching { canon.readText(Charsets.UTF_8) }.getOrNull()
            ?: return "Blocked: script cannot be read for inspection: $raw"
        // Comments are stripped (quote-aware) so a comment that merely
        // mentions a path or a dangerous command cannot block the script.
        // The scan itself runs in script mode (scriptDepth > 0).
        return deny(stripScriptComments(content), workspaceRoot, cwd, skill, denied, scriptDepth + 1, scanBudget)
    }

    /**
     * A command run by explicit path (./deploy.sh, bin/setup.sh, /abs/x.sh):
     * a candidate when the file exists, is inside the workspace and looks
     * like a script (known extension, or a shebang). Bare names are NOT
     * candidates: the shell resolves them through PATH, not the cwd, so a
     * workspace file that merely shares the name (e.g. ./test) must not
     * block the `test` builtin.
     */
    private fun directExecutionCandidate(
        sub: List<String>,
        cmdIndex: Int,
        workspaceRoot: File,
        cwd: File?,
    ): ScriptCandidate? {
        val token = sub.getOrNull(cmdIndex) ?: return null
        if ('/' !in token || '$' in token || '`' in token) return null
        val file = if (File(token).isAbsolute) File(token) else File(cwd ?: workspaceRoot, token)
        val canon = runCatching { file.canonicalFile }.getOrNull() ?: return null
        val rootCanon = runCatching { workspaceRoot.canonicalPath }.getOrNull() ?: return null
        if (!isWithin(canon.path, rootCanon)) return null
        if (!canon.isFile) return null
        if (canon.name.substringAfterLast('.', "") in SCRIPT_EXTENSIONS) {
            return ScriptCandidate(token, required = false)
        }
        val hasShebang = runCatching {
            canon.inputStream().use { input ->
                val buf = ByteArray(2)
                input.read(buf) == 2 && buf[0] == 0x23.toByte() && buf[1] == 0x21.toByte()
            }
        }.getOrDefault(false)
        return if (hasShebang) ScriptCandidate(token, required = false) else null
    }

    /** Drops #-comments (quote-aware) from script text before scanning. */
    private fun stripScriptComments(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        var quote = '\u0000'
        var atWordStart = true // '#' starts a comment only at the start of a word
        while (i < text.length) {
            val c = text[i]
            when {
                quote != '\u0000' -> {
                    out.append(c)
                    if (c == '\\' && i + 1 < text.length) {
                        out.append(text[i + 1])
                        i += 2
                    } else {
                        if (c == quote) quote = '\u0000'
                        i++
                    }
                    atWordStart = false
                }
                c == '\'' || c == '"' -> {
                    quote = c
                    out.append(c)
                    atWordStart = false
                    i++
                }
                c == '#' && atWordStart -> {
                    while (i < text.length && text[i] != '\n') i++
                }
                c == '\n' -> {
                    out.append(c)
                    atWordStart = true
                    i++
                }
                c.isWhitespace() || c == ';' || c == '|' || c == '&' || c == '(' || c == ')' -> {
                    out.append(c)
                    atWordStart = true
                    i++
                }
                else -> {
                    out.append(c)
                    atWordStart = false
                    i++
                }
            }
        }
        return out.toString()
    }

    /**
     * Blanks the inside of single/double quotes and #-comments (keeps
     * newlines and positions) so the top-level danger patterns do not fire
     * on text that merely MENTIONS a dangerous command. Only used for the
     * danger-pattern scan of script bodies; the token/path checks still see
     * the real text, so real invocations are still caught.
     */
    private fun blankQuotedAndComments(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        var quote = '\u0000'
        while (i < text.length) {
            val c = text[i]
            when {
                quote != '\u0000' -> {
                    if (c == '\\' && i + 1 < text.length) {
                        out.append(' ')
                        out.append(' ')
                        i += 2
                    } else if (c == quote) {
                        quote = '\u0000'
                        out.append(c)
                        i++
                    } else {
                        out.append(if (c == '\n') '\n' else ' ')
                        i++
                    }
                }
                c == '\'' || c == '"' -> {
                    quote = c
                    out.append(c)
                    i++
                }
                c == '#' -> {
                    while (i < text.length && text[i] != '\n') {
                        out.append(' ')
                        i++
                    }
                }
                else -> {
                    out.append(c)
                    i++
                }
            }
        }
        return out.toString()
    }

    // ---- H-07: infrastructure denylist ------------------------------------

    /**
     * Canonical infrastructure directories the policed path must never touch.
     * A path is denied when it sits inside a denied root and outside every
     * allowed carve-out. Unresolvable roots are dropped at construction.
     */
    private class DeniedRoots(denied: Collection<File>, allowed: Collection<File>) {
        private val deniedPaths = denied.mapNotNull { runCatching { it.canonicalPath }.getOrNull() }.distinct()
        private val allowedPaths = allowed.mapNotNull { runCatching { it.canonicalPath }.getOrNull() }.distinct()
        val isEmpty: Boolean get() = deniedPaths.isEmpty()
        fun isDenied(canonicalPath: String): Boolean {
            if (deniedPaths.none { canonicalPath == it || canonicalPath.startsWith("$it/") }) return false
            return allowedPaths.none { canonicalPath == it || canonicalPath.startsWith("$it/") }
        }

        companion object {
            val EMPTY = DeniedRoots(emptyList(), emptyList())
        }
    }

    /**
     * Infrastructure below the app files dir that the interactive terminal
     * must never touch, even though it sits below the filesDir workspace
     * root: the Pocket Linux prefix, the Android SDK, other sessions'
     * staging, editor checkpoints, the provider-key prefs and the databases.
     * Deliberately NOT denied: terminal-cwd/ (the terminal's own working
     * directory) and builds/ (user-visible outputs).
     */
    fun infraDeniedRoots(filesDir: File): List<File> {
        val appDir = filesDir.parentFile ?: filesDir
        return listOf(
            File(filesDir, "linux"),
            File(filesDir, "android-sdk"),
            File(filesDir, "linux-workspaces"),
            File(filesDir, "checkpoints"),
            File(appDir, "shared_prefs"),
            File(appDir, "databases"),
        )
    }

    /**
     * Same denylist for a Pocket Linux session, minus the prefix itself: the
     * guest's rewritten paths point into filesDir/linux/ (its /etc, /usr,
     * ...), so denying linux/ would break the guest. The session's own
     * staging directory must be passed as an allowedRoot by the caller.
     *
     * M-14: this list is INDICATIVE only. The guest-path rewrite (guest
     * absolute paths mapped to host paths) is a best-effort text transform,
     * not a sandbox: it does not see paths the guest builds at runtime
     * (concatenation, variables, relative paths), and it does not constrain
     * the guest at all. The actual boundary is proot (PocketLinuxRuntime):
     * the guest runs inside the proot rootfs and can only touch host paths
     * the runtime binds into it. Do not promise more than that — in
     * particular, do not claim the rewrite stops a guest from reaching the
     * app's files dir, because any path the runtime binds is reachable by
     * design and any path it does not bind is unreachable by proot, not by
     * this list.
     */
    fun linuxTerminalDeniedRoots(filesDir: File): List<File> {
        val appDir = filesDir.parentFile ?: filesDir
        return listOf(
            File(filesDir, "linux-workspaces"),
            File(filesDir, "android-sdk"),
            File(filesDir, "checkpoints"),
            File(appDir, "shared_prefs"),
            File(appDir, "databases"),
        )
    }
    private val SKILL_READERS = setOf(
        "cat", "head", "tail", "ls", "stat", "file", "wc", "sort", "diff", "cmp", "less", "more", "tree", "du",
        "sha1sum", "sha256sum", "md5sum", "grep", "egrep", "fgrep", "rg", "xxd", "od", "readlink", "realpath",
        "test", "[", "find", "cp", "python", "python3", "node", "bash", "sh", "perl", "ruby",
    )
    private val FIND_ACTIONS = setOf("-delete", "-exec", "-execdir", "-ok", "-okdir", "-fprint", "-fprint0", "-fprintf", "-fls")

    /**
     * App-private scratch mirror for when SELinux denies the shell uid
     * /data/local/tmp access on newer builds: owned by this app's uid,
     * so the linker workaround still works on both package ids.
     */
    const val SCRATCH_APPDATA = "/data/data/com.x4r.nexcode/files/.harness-scratch"
    const val SCRATCH_APPDATA_DEBUG =
        "/data/data/com.x4r.nexcode.debug/files/.harness-scratch"

    /** Every exec-capable scratch root for all flavors of this app. */
    val SCRATCH_ROOTS = listOf(SCRATCH_TMP, SCRATCH_APPDATA, SCRATCH_APPDATA_DEBUG)
}

/** Installed skill and plugin folders, as canonical paths. The shell may read and run what is inside, never change it. */
class SkillFolders(folders: Collection<File>) {
    private val paths = folders.mapNotNull { runCatching { it.canonicalPath }.getOrNull() }.distinct()
    val isEmpty: Boolean get() = paths.isEmpty()
    fun contains(canonical: String): Boolean = paths.any { canonical == it || canonical.startsWith("$it/") }

    companion object { val NONE = SkillFolders(emptyList()) }
}

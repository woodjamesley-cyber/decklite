package dev.decklite.core.runtime.proot

import java.io.File

/** A fully resolved command line and environment for one PRoot launch. */
data class ProotInvocation(
    val argv: List<String>,
    val environment: Map<String, String>,
    val workingDirectory: File,
) {
    val displayCommand: String get() = argv.joinToString(separator = " ")
}

/**
 * Options that map to documented PRoot command line switches.
 * `--kill-on-exit` and `--link2symlink` are Termux patches that this build includes; the
 * binary is checked for them in `ProotCommandBuilder.REQUIRED_SWITCH`.
 *
 * `--link2symlink` is on by default because Android forbids hard links for apps. Programs in
 * the guest that call `link()` (dpkg, apt, some installers) get a symbolic link instead.
 */
data class ProotOptions(
    val fakeRoot: Boolean = true,
    val killOnExit: Boolean = true,
    val link2Symlink: Boolean = true,
    val verbose: Int? = null,
)

/**
 * Builds the PRoot command line.
 *
 * Only documented options are generated: `-r/--rootfs`, `-w/--cwd`, `-0/--root-id`,
 * `-b/--bind`, `-v/--verbose`, and the Termux `--kill-on-exit` / `--link2symlink` switches
 * that are present in the packaged binary.
 *
 * PRoot's built-in loader path points at the Termux prefix, so `PROOT_LOADER` must always be
 * set to the loader that this APK ships. `PROOT_TMP_DIR` keeps PRoot's temporary files inside
 * app storage. `LD_LIBRARY_PATH` points at the native library directory so the Android linker
 * finds the packaged `libtalloc.so` and `libandroid-shmem.so`.
 */
class ProotCommandBuilder(
    private val prootBinary: File,
    private val loaderBinary: File,
    private val rootfsDir: File,
    private val tmpDir: File,
    private val binds: List<String> = DEFAULT_BINDS,
) {

    fun build(
        command: List<String>,
        guestWorkingDirectory: String = "/root",
        options: ProotOptions = ProotOptions(),
        extraEnvironment: Map<String, String> = emptyMap(),
    ): ProotInvocation {
        require(command.isNotEmpty()) { "A command is required" }
        require(guestWorkingDirectory.startsWith("/")) {
            "Guest working directory must be absolute, got '$guestWorkingDirectory'"
        }

        val argv = ArrayList<String>()
        argv += prootBinary.absolutePath
        if (options.killOnExit) argv += "--kill-on-exit"
        argv += "-r"
        argv += rootfsDir.absolutePath
        argv += "-w"
        argv += guestWorkingDirectory
        if (options.fakeRoot) argv += "-0"
        if (options.link2Symlink) argv += "--link2symlink"
        options.verbose?.let { level ->
            argv += "-v"
            argv += level.toString()
        }
        binds.forEach { bind ->
            argv += "-b"
            argv += bind
        }
        argv += command

        val environment = linkedMapOf(
            "PROOT_LOADER" to loaderBinary.absolutePath,
            "PROOT_TMP_DIR" to tmpDir.absolutePath,
            // The packaged proot links libtalloc.so and libandroid-shmem.so. Its own RUNPATH
            // points at the Termux prefix, which does not exist here, so the app's native
            // library directory must be on the search path.
            "LD_LIBRARY_PATH" to prootBinary.absoluteFile.parent,
            "HOME" to "/root",
            "PATH" to "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "TERM" to "xterm-256color",
            "LANG" to "C.UTF-8",
        )

        extraEnvironment.toSortedMap().forEach { (name, value) ->
            require(name.matches(ENV_NAME)) { "Invalid environment name '$name'" }
            environment[name] = value
        }

        return ProotInvocation(
            argv = argv.toList(),
            environment = environment,
            workingDirectory = tmpDir,
        )
    }

    companion object {
        /**
         * These host paths are bound into the guest because a Linux userspace needs them.
         * They are the same entries that PRoot's own `-R` alias binds.
         */
        val DEFAULT_BINDS: List<String> = listOf("/dev", "/proc", "/sys")

        /** Switch that must exist in the packaged binary for the generated command line. */
        const val REQUIRED_SWITCH = "--kill-on-exit"

        private val ENV_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
    }
}

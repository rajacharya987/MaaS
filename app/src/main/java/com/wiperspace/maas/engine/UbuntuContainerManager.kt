package com.wiperspace.maas.engine

import android.content.Context
import android.os.Build
import android.os.Environment
import android.system.Os
import android.util.Log
import androidx.compose.ui.graphics.Path
import com.wiperspace.maas.model.LogEntry
import com.wiperspace.maas.model.LogLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.log

data class UbuntuState(
    val isInstalled: Boolean = false,
    val isInstalling : Boolean = false,
    val progressMessage: String = "Ready",
    val error: String? = null,
    val rootfsPath: String ="",
    val version: String = "Ubuntu 24.04 LTS (Noble)"
)

class UbuntuContainerManager(
    private val context: Context,
    private val directTermuxSDK: DirectTermuxSDK,
    private val logCallBack: (LogEntry) -> Unit = {}
) {
    private val scope = CoroutineScope(Dispatchers.IO)
    val filesDir: File = context.filesDir
    val launcherScript: File = File(filesDir, "launch_ubuntu.sh")

    private val _ubuntuState = MutableStateFlow(
        UbuntuState(
            isInstalled = isUbuntuInstalled(),
            rootfsPath = ubuntuDir.absolutePath
        )
    )
    val ubuntuState: StateFlow<UbuntuState> = _ubuntuState.asStateFlow()

    init {
        refreshState()
    }

    fun isUbuntuInstalled(): Boolean {
        val bash1 = File(ubuntuDir, "bin/bash")
        val bash2 = File(ubuntuDir, "usr/bin/bash")
        val prootBin = File(directTermuxSDK.binDir, "proot")
        return (bash1.exists() || bash2.exists()) && ubuntuDir.isDirectory && prootBin.exists() && prootBin.canExecute()
    }

    fun refreshState(){
        val hasRootfs = (File(ubuntuDir,"bin/bash").exists() || File(ubuntuDir,"usr/bin/bash").exists()) && ubuntuDir.isDirectory
        val installed = isUbuntuInstalled()
        _ubuntuState.value = _ubuntuState.value.copy(
            isInstalled = installed,
            rootfsPath = ubuntuDir.absolutePath,
            statusMessage = if (installed) "Ubuntu 24.04 LTS Container Active" else if (hasRootfs) "Initializing Proot virtualization.." else "Ready to install"
        )
        if (hasRootfs) {
            setupLauncherScript()
            scope.launch(Dispatchers.IO) {
                try {
                    ensurePRootInstalled()
                    val nowInstalled = isUbuntuInstalled()
                    if (nowInstalled != _ubuntuState.value.isInstalled) {
                        _ubuntuState.value = _ubuntuState.value.copy(
                            isInstalled = nowInstalled,
                            statusMessage = if (nowInstalled) "Ubuntu 24.04 LTS Container Active" else "Ready to Install"
                        )
                    }
                } catch (_: Exception) {}
            }
        }
    }

    fun getDeviceUbuntuArch(): String {
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        return when {
            abi.contains("arm64") -> "arm64"
            abi.contains("x86_64") -> "amd64"
            abi.contains("armeabi") -> "armhf"
            abi.contains("x86") -> "i386"
            else -> "arm64"
        }
    }

    fun getUbuntuDownloadUrls(): List<String> {
        val arch = getDeviceUbuntuArch()
        return listOf(
            //cdn
            "https://mirrors.mit.edu/ubuntu-cdimage/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-${arch}.tar.gz",
            "https://mirror.leaseweb.com/ubuntu-cdimage/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-${arch}.tar.gz",
            "https://chimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-${arch}.tar.gz",
            //fallback
            "https://mirrors.mit.edu/ubuntu-cdimage/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.4-base-${arch}.tar.gz",
            "https://mirror.leaseweb.com/ubuntu-cdimage/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.4-base-${arch}.tar.gz"
        )
    }

    fun getUbuntuDownloadUrl(): String {
        return getUbuntuDownloadUrls().first()
    }

    fun installUbuntu(onFinished: (Boolean) -> Unit = {}) {
        if (_ubuntuState.value.isInstalling) return

        scope.launch( Dispatchers.IO ) {
            _ubuntuState.value = _ubuntuState.value.copy(
                isInstalling = true,
                progressPercent = 0,
                statusMessage = "Initializing ubuntu container environment..",
                error = null
            )
            logCallBack(LogEntry(level = LogLevel.INFO, message = "Starting Ubuntu Proot container installation.."))

            try {
                _ubuntuState.value = _ubuntuState.value.copy(
                    progressPercent = 5,
                    statusMessage = "Verifing PRoot virtualization engine.."
                )
                ensurePRootInstalled()

                val tarGzFile = File(ubuntuDir, "bin/bash").exists() || File(ubuntuDir, "usr/bin/bash").exists()) && ubuntuDir.isDirectory
                if (hasExistingUbuntu) {
                    _ubuntuState.value = _ubuntuState.value.copy(
                        progressPercent = 70,
                        statusMessage = "verified existing ubuntu filesystem.."
                    )
                    logCallBack(LogEntry(level = LogLevel.INFO, message = "Existing ubuntu rootfs already present in ${ubuntuDir.absolutePath}, skipping re-extraction."))
                } else {
                    val tarGzFile = File(filesDir, "ubuntu-base.tar.gz")

                    if (tarGzFile.exists() && tarGzFile.length() < 25_000_000L) {
                        tarGzFile.delete()
                    }

                    if (!tarGzFile.exists() || tarGzFile.length() < 25_000_000L) {
                        val candidates = mutableListOf<File>()
                        try {
                            context.getExternalFilesDirs(null)?.let { extDir ->
                                File(extDir, "ubuntu-base.tar.gz").let {if (it.exists() && it.canRead() && it.length() >= 25_000_000L) candidates.add(it) }
                            }
                        } catch (_: Exception) {}
                        for (cached in candidates) {
                            try {
                                _ubuntuState.value = _ubuntuState.value.copy(progressPercent = 30, statusMessage = "Loading cached Ubuntu rootfs from storage..")
                                logCallBack(LogEntry(level = LogLevel.INFO, message = "Found cached Ubuntu rootfs at ${cached.absolutePath}, copying..."))
                                cached.copyTo(tarGzFile, overwrite = true)
                                if (tarGzFile.length() >= 25_000_000L) break
                            } catch (_: Exception) {}
                        }
                    }

                    if(!tarGzFile.exists() || tarGzFile.length() < 25_000_000L) {
                        val urls = getUbuntuDownloadUrl()
                        _ubuntuState.value = _ubuntuState.value.copy(
                            progressPercent = 10,
                            statusMessage = "downloading ubuntu 24.04 base rootfs (~29 MB) ..."
                        )
                        logCallBack(LogEntry(level = LogLevel.INFO, message = "Downloading Ubuntu rootfs from CDN"))

                        val ok = directTermuxSDK.downloadResilientFile(
                            urls = urls,
                            destFile = tarGzFile,
                            minExpectedSize = 9_000L
                        ) {dlBytes, totalBytes, pct ->
                            val totalProgress = 10+(pct * 0.45).toInt()
                            val mb = String.format(java.util.Locale.US, "%.1f", dlBytes/(1024f * 1024f))
                            val status = if (totalBytes > 0) {
                                val totalMb = String.format(java.util.Locale.US, "%.1f", totalBytes / (1024f* 1024f))
                                "Downloading Ubuntu 24.04: $mb MB / $totalMb MB ($pct%)"
                            } else
                            {
                                "Downloading Ubuntu 24.94: $mb MB..."
                            }
                            _ubuntuState.value = _ubuntuState.value.copy(
                                progressPercent = totalProgress,
                                statusMessage = status
                            )
                        }

                        if (!ok || !tarGzFile.exists() || tarGzFile.length() < 25_000_000L) {
                            throw IllegalStateException("Failed to download valid Ubuntu rootfs archive (>25MB)")
                        }

                        try {
                            context.getExternalFilesDirs(null)?.let { extDir ->
                                val extCache = File(extDir, "ubuntu-base.tar.gz")
                                if (!extCache.exists() || extCache.length() != tarGzFile.length()) {
                                    tarGzFile.copyTo(extCache, overwrite = true)
                                }
                            }
                        } catch (_: Exception) {}
                    }

                    _ubuntuState.value = _ubuntuState.value.copy(
                        progressPercent = 60,
                        statusMessage = "Extracting Ubuntu filesystem via PRoot..."
                    )
                    logCallBack(LogEntry(level = LogLevel.INFO, message = "Unpacking ubuntu rootfs into ${ubuntuDir.absolutePath}"))
                    ubuntuDir.mkdirs()
                    val extracted = extractRootfsWithPRoot(tarGzFile,ubuntuDir)
                    tarGzFile.delete()

                    if (!extracted || isUbuntuInstalled()) {
                        throw IllegalStateException("Rootfs extraction failed to produce valid Ubuntu userland")
                    }
                }

                _ubuntuState.value = _ubuntuState.value.copy(
                    ProgressPercent = 85,
                    statusMessage = "Configuring DNS, package Mirrors, and Container Paths..."
                )

                setupLauncherScript()
                _ubuntuState.value = _ubuntuState.value.copy(
                    isInstalled = true,
                    isInstalling = false,
                    progressPercent = 100,
                    statusMessage = "Ubuntu 24.04 LTS Container Ready!"
                )
                logCallBack(LogEntry(level = LogLevel.INFO, message = "Ubuntu 24.04 LTS container successfully installed and configured!"))
                _ubuntuState.value = _ubuntuState.value.copy(
                    isInstalling = false,
                    error = e.message ?: "Installation failed",
                    statusMessage =  "Installation failed: ${e.message}"
                )
                withContext(Dispatchers.Main) {
                    onFinished(false)
                }
            }
        }
    }

    private fun installDebPackage(
        debUrls : List<String>,
        debName: String,
        minSize: Long,
        destLibDir: File,
        dpkgDeb: String
    ): Boolean{
        val tempDeb = File(directTermuxSDK.filesDir, debName)
        val extractDir = File(directTermuxSDK.filesDir, "${debName}_extract").apply {
            deleteRecursively()
            mkdirs()
        }

        try {
            val downloaded = directTermuxSDK.downloadResilientFile(
                urls = debUrls,
                destFile = tempDeb,
                minExpectedSize = minSize,
                stallTimeoutMs = 15_000L
            ) {_, _, _ ->}

            if (!downloaded || !tempDeb.exists() || tempDeb.length() < minSize) {
                logCallBack(LogEntry(level = LogLevel.WARN, message = "Failed to download $debName"))
                return false
            }

            val extractOk = if (dpkgDeb.exists() && dpkgDeb.canExecute()) {
                val pb = ProcessBuilder(dpkgDeb.absolutePath, "-x", tempDeb.absolutePath, extractDir.absolutePath)
                pb.environment()["PATH"] = "${directTermuxSDK.binDir.absolutePath}:/system/bin:/system/xbin"
                pb.environment()["LD_LIBRARY_PATH"] = "${directTermuxSDK.libDir.absolutePath}:/system/lib64:/system/lib"
                pb.redirectErrorStream(true)
                val proc = pb.start()
                val out = proc.inputStream.bufferedReader().readText()
                val code = proc.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)
                logCallBack(LogEntry(level = LogLevel.INFO, message = "dpkg-deb $debName exit= ${proc.exitValue()}, ${out.take(100)}"))
                proc.exitValue() == 0
            } else {
                val pfx = directTermuxSDK.usrDir.absolutePath
                val script = ""
                    cd "${extractDir.absolutePath}"
                    /system/bin/toybox ar x "${tempDeb.absolutePath" 2>/dev/null || true
                        for f in data.tar.xz data.tar.gz data.tar.bz2 data.tar; do
                        [-f "${'$'}f"] || continue
                        export LD_LIBRARY_PATH = "$pfx/lib:/system/lib64:/system/lib"
                        export PATH = "$pfx/bin:/system/bin"
                        "$pfx/bin/tar" -xf "${'$'}f" -C "${extractDir.absolutePath}" 2>/dev/null && break
                        /system/bin/toybox tar -xf "${'$'}f" -C "${extractDir.absolutePath}" 2>/dev/null && break
                        done
                    "".trimIndent()

                    val pb = ProcessBuilder("/system/bin/sh", "-c", script)
                    pb.redirectErrorStream(true)
                    pb.start().waitFor(30, java.util.concurrent.TimeUnit.SECONDS)
                        true
            }
                if (!extractDir) return false

                var copied = 0
                extractDIr.walkTopDown().ForEach {false ->
                    if (!file.isFile && !java.nio.file.Files.isSymbolicLink(file.toPath())) return@ForEach
                    val name = file.name
                    val dest = when {
                        name.endsWith(".so") || name.contains(".so.") -> File(destLibDir, name)
                        file.parentFile?.name in ListOf("bin","sbin") -> File(directTermuxSDK.binDir,name)

                        else -> null
                    }

                    if(dest != null) {
                        try {
                            dest.parentFile?.mkdirs()
                            val bytes = java.nio.file.Files.readAllBytes(file.toPath())
                            dest.writeBytes(bytes)
                            dest.setReadable(true,false)
                            if (dest.parentFile?.absolutePath == directTermuxSDK.binDir.absolutePath) {
                                dest.setExecutable(true,false)
                            }
                            try {
                                android.system.Os.chmod(dest.absolutePath, if (dest.parentFile == destLibDir) 420 else 493)
                            } catch (_: Exception) {}
                            copied++
                            logCallBack(LogEntry(level = LogLevel.INFO, message= "Installed: ${dest.name} (${dest.length() bytes}"))
                        } catch (e: Exception) {
                            logCallBack(LogEntry(level = LogLevel.WARN, message = "Failed to copy ${file.name}: ${e.message}"))
                        }
                    }
                }
                logCallBack(LogEntry(level = LogLevel.INFO, message = "$debName: extracted $copied files"))
                return copied > 0
                } catch (e: Exception) {
                    logCallBack(LogEntry(level = LogLevel.WARN, message = "installDebPackage($debName) error: ${e.message}"))
                return false
            } finally {
                tempDeb.delete()
                extractDir.deleteRecursively()
            }
        }

        private fun ensurePRootInstalled() {

            val prootBin = File(directTermuxSDK.binDir, "proot")
            val prootLoader = File(directTermuxSDK.usrDir,"libtalloc.so.2")
            val shemLib = File(directTermuxSDK.libDir, "libandroid-shem.so")

            fun prootRunnable(): Boolean {
                if (!prootBin.exists() || !prootBin.canExecute()) return false
                    return try{
                        val testPb = ProcessBuilder(prootBin.absolutePath, "--version")
                        testPb.environment()["LD_LIBRARY_PATH"] =
                            "${directTermuxSDK.libDir.absolutePath}:/system/lib64:/system/lib"
                        testPb.environment()["PATH"] = "${directTermuxSDK.binDir.absolutePath}:/system/bin"
                        testPb.redirectErrorStream(true)
                        val p = testPb.start()
                        val out = p.inputStream.bufferedReader().readText()
                        p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
                        val rc= p.exitValue()
                        logCallBack(LogEntry(level = LogLevel.INFO, message = "proot --version rc=$rc, output=${e.message}"))
                        false
                    }
            }

            if (prootBin.exists() && prootBin.canExecute() && prootLoader.exists() && tallocLib.exists() && shemLib.exists()) {
                logCallBack(LogEntry(level = LogLevel.INFO, message = "Proot and shared libraries present, verifying executable..."))
            }
            if (prootRunnable()) {
                logCallBack(LogEntry(level = LogLevel.INFO, message = "PRoot already available and running correctly"))
                return
            }
            logCallBack(LogEntry(level = LogLevel.WARN, message = "PRoot exists but failed runnable check - reinstalling dependencies"))
        } else {
            logCallBack(LogEntry(level = LogLevel.INFO, message = "PRoot not ready : bin = ${[prootBin.exists()].exists()}, loader = ${prootLoader.exists()}, libtalloc=${talloc=${tallocLib.exists()}, shmem = ${shmemLib.exists()}. Installing..."))
        }
                if (!directTermuxSDK.isBootstrapped()) {
                    logCallBack(LogEntry(level = LogLevel.INFO, message = "Bootstrapping Termux subsystem for PRoot dependenct..."))
                    val bootstrapOk = directTermuxSDK.downloadAndInstallBootstrapSync()
                    if (!bootstrapOk) {
                        logCallBack(LogEntry(level = LogLevel.WARN, message = "Bootstrap install returned false - will still atttempt proot extraction"))
                    }
                    else{
                        logCallBack(LogEntry(level = LogLevel.INFO, message = "Termux already bootstrapped at ${directTermuxSDK.usrDir.absolutePath}"))
                    }
                    val termuxArch = when (directTermuxSDK.getDeviceArch()) {
                        "aarch64", "arm64" -> "aarch64"
                        "x86_64", "amd64" -> "x86_64"
                        "i688", "x86" -> "i686"
                        else -> "arm"
                    }

                    try {
                        val assetPrefix = "proof/$termuxArch"
                        var hasAsset = false
                        try {
                            context.assets.open("$assetPrefix/proot").use { hasAsset }
                        } catch (_: Exception ) {}

                        if (hasAsset) {
                            logCallBack(LogEntry(level = LogLevel.INFO, message = "Installing bundles PRoot virtualizaion binaries from APK assets ($termuxArch)..."))
                            prootBin.parentFile?.mkdirs()
                            context.assets.open("$assetPrefix/proot").use { hasAsset = it.available() > 0}
                    } catch (_: Exception) { }

                        if (hasAsset) {
                            logCallBack(LogEntry(level = LogLevel.INFO, message = "Installing bundles PRoot virtualizaion binaries from APK assets ($termuxArch)..."))
                            context.parentFile?.mkdirs()
                            context.assets.open("$assetPrefix/proot").use { inputStream ->  ->
                                prootBin.outputStream().use {output -> input.copyTo(output) }
                            }

                            prootBin.setExecutable(true, false)
                            try {
                                android.system.Os.chmod(prootBin.absolutePath, 493) } catch (_: Exception) {}

                            prootLoader.parentFile?.mkdirs()
                            context.assets.open("$assetPrefix/loader").use { input ->
                                prootLoader.outputStream().use {output -> input.copyTo(output)}
                        }
                            prootLoader.setExecutable(true, false)
                            try { android.system.Os.chmod(prootLoader.absolutePath, 493)} catch (_: Exception) {}

                            try {
                            val loader32File = File(directTermuxSDK.usrDir, "libexec/proot/loader32")
                                context.assets.open("$assetPrefix/loader32").use { input ->
                                    loader32File.outputStream().use { output -> input.copyTo(output) }
                            }
                                loader32File.setExecutable(true, false)
                                try {
                                    android.system.Os.chmod(loader32File.absolutePath, 493) } catch (_: Exception {}
                                    ) catch (_: Exception) {}

                                directTermuxSDK.libDir.mkdirs()
                                context.assets.open("$assetPrefix/libtalloc.so.2").use { input ->
                                    loader32File.setExecutable(true, false)
                                    try { android.system.Os.chmod(loader32File.absolutePath, 493) } catch (_: Exception) {}

                                    directTermuxSDK.libDir.mkdirs()
                                    context.assets.open("$assetPrefix/libtalloc.so.2").use { input ->
                                        tallocLib.outputStream().use {output -> input.copyTo(output)}
                                    }
                                    try {
                                        File(directTermuxSDK.libDir, "libtalloc.so").let {
                                            if (!it.exists()) tallocLib.copyTo(it, overwrite = true)
                                        }
                                        android.system.Os.chmod(tallocLic.absolutePath,420)
                                    } catch (_: Exception) {}

                                    context.assets.open("$assetPrefix/libandroid-shmem.so").use { input ->
                                        shmemLib.outputStream().use { outputStream ->  -> input.copyTo((output)) }
                                    }
                                    try {
                                        android.system.Os.chmod(shmemLib.absolutePath, 420)
                                    } catch (_: Exception) {}

                                    if (prootRunnable()) {
                                        logCallBack(LogEntry(level = LogLevel.SUCCESS, messgae = "PRoot virtualization engine verified and active from bundled assets!"))
                                        return
                                    }
                            }
                        } catch (e: Exception) {
                            logCallBack(LogEntry(level = LogLevel.WARN, message = "Bundles asset PRoot extraction warning: ${e.message}"))
                            }

                            val dpkgDeb = File(directTermuxSDK.binDir, "dpkg-deb")
                            logCallBack(LogEntry(level = LogLevel.INFO, message = "dpkg-deb available: &{dpkgDeb.exists() && dpkgDeb.canexecute()} at ${dpkgDeb.absolutePath}"))

                            if(!tallocLib.exists()) {
                                logCallBack(LogEntry(level = LogLevel.INFO, message = "Installing libtalloc2 (proot dependency)..."))
                                installDebPackage(
                                    debUrls = ListOf(
                                        "https://mirror.mwt.me/termux/main/pool/main/libt/libtalloc/libtalloc_2.5.0+${termuxArch}.deb"
                                    ),
                                    debName = "libtalloc_temp.deb",
                                    minSize = 20_000L,
                                    destLibDir = directTermuxSDK.libDir,
                                    dpkgDeb = dpkgDeb,
                                    termuxArch = termuxArch
                                )
                                if (tallocLib.exists()) {
                                    logCallBack(LogEntry(level = LogLevel.SUCCESS, message = "libtalloc2 installed: ${tallocLib.absolutePath}"))
                                } else {
                                    logCallBack(LogEntry(level = LogLevel.WARN, message = "libtalloc2 install failed, proot may not run"))
                                }
                            } else {
                                logCallBack(LogEntry(level = LogLevel.INFO, message = "libtalloc2 already present"))
                            }

                            if (!shmemLib.exists()) {
                                logCallBack(LogEntry(level - LogLevel.INFO, message = "Installing libandroid-shmem (proof dependency)..."))
                                installDebPackage(
                                    debUrls = ListOf(
                                        "https://mirror.mwt.me/termux/main/pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_${termuxArch}.deb",
                                        "https://packages.termux.dev/apt/termux-main/pool/main/liba/libandroid-shmem.libandroid-shmem_0.7_${termuxArch}.deb",
                                        "https://mirror.sjtu.edu.cn/termux/apt/termux-main/pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_${termuxArch}.deb"
                                    ),
                                    debName = "libandroid_shmem_temp.deb",
                                    minSize = 4_000L,
                                    destLibDir = directTermuxSDK.libDir,
                                    dpkgDeb = dpkgDeb,
                                    termuxArch = termuxArch
                                )

                                if (!shmemLib.exists()) {
                                    logCallBack(LogEntry(level = LogLevel.INFO, message = "Installing libandroid-shmem (proot dependency)..."))
                                    installDebPackage(
                                        debUrls = listOf(
                                            "https://mirror.mwt.me/termux/main/pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_${termuxArch}.deb",
                                            "https://packages.termux.dev/apt/termux-main/pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_${termuxArch.deb}"
                                        ),
                                        debName = "libandroid_shmem_temp.deb",
                                        minSize = 4_000L,
                                        destLibDir = directTermuxSDK.libDir,
                                        dpkgDeb = dpkgDeb,
                                        termuxArch = termuxArch
                                    )

                                    if (shmemLib.exists()) {
                                        logCallBack(LogEntry(level = LogLevel.SUCCESS, message = "libandroid-shmem installed: ${shmemLib.absolutePath}"))
                                    } else {
                                        logCallBack(LogEntry(level = LogLevel.WARN, message = "libandroid-shmem install failed, proot may fail to link"))
                                    }
                                } else {
                                    logCallBack(LogEntry(level = LogLevel.INFO, message = "libandroid-shmem already present"))
                                }

                                if (dpkgDeb.exists() && dpkgDeb.canExecute()) {
                                    val mirros = listOf(
                                        "https://mirror.mwt.me/termux/main/pool/main/p/proot/proot_5.1.107.96_${termuxArch}.deb",
                                        "https://packages.termux.dev/apt/termux-main/pool/p/proot/proot_5.1.107.96_${termuxArch}.deb",
                                        "https://https://termux.librehat.com/apt/termux-main/pool/main/p/proot/proot_5.1.107.96_${termuxArch}.deb"
                                    )
                                    try {
                                        logCallBack(LogEntry(level - LogLevel.INFO, message = "Downloading PRoot .deb package ($termuxArch)..."))
                                        val tempDeb = File(directTermuxSDK.filesDir, "proot_temp.deb")
                                        val downloaded = directTermuxSDK.downloadResilientFile(
                                            urls = mirros,
                                            destFile = tempDeb,
                                            minExpectedSize = 50_000L,
                                            stallTimeoutMs = 15_000L
                                        ) {_, _, _ -> }

                                        logCallBack(LogEntry(level = LogLevel.INFO, message = "PRoot deb downlaod result: $downloaded, size ${if (tempDeb.exist()) tempDeb.length() else 0}"))

                                        if (downloaded && tempDeb.exists() && tempDeb.length() > 50_000) {
                                            val extractDir = File(directTermuxSDK.filesDir, "proot_extract").apply {
                                                deleteRecursively()
                                                mkdirs()
                                            }
                                        }

                                        if (downloaded && File(directTermuxSDK.filesDir, "proot_extract").apply {
                                            deleteRecursively()
                                                mkdirs()
                                            }

                                            val pb = ProcessBuilder(dpkgDeb.absolutePath, "-x", tempDeb.absolutePath, extractDir.absolutePath)
                                            pb.environment()["PATH"] = "${directTermuxSDK.binDir.absolutePath}:/system/lib:/system/xbin"
                                            pb.environment()["LD_LIBRARY_PATH"] = "${directTermuxSDK.libDir.absolutePath}:/system/lib64:/system/lib"
                                            pb.redirectErrorStream(true)
                                            val dpkgProcess = pb.start()
                                            val dpkgOutput = dpkgProcess.inputStream.bufferedReader().readText()
                                            val code = dpkgProcess.waitFor()
                                            logCallBack(LogEntry(level = LogLevel.INFO, message = "dpkg-deb exit=$code, output = ${dpkgOutput.take(200)}"))

                                            if (code == 0) {
                                                val possibleBinPaths = listOf(
                                                    File(extractDir, "data/data/com/termux/files/usr/bin/proot"),
                                                    File(extractDir, "usr/bin/proot"),
                                                    File(extractDir, "bin/proot")
                                                )

                                                val possibleLoaderPaths = listOf (
                                                    File(extractDir, "data/data/com.termux/files/usr/libexec/proot/loader"),
                                                    File(extractDir, "usr/libexec/proot/loader"),
                                                    File(extractDir, "libexec/proot/loader")
                                                )

                                                val allExtracted = extractDir.walkTopDown().filter { it.isFile }.map { it.absolutePath.removePrefix(extractDir.absolutePath) }.take(30).joinToString { ", " }
                                                logCallback(LogEntry(level = LogLevl.INFO, message = "deb extracted files: $allExtracted"))
                                                val extractedBin = possibleBinPaths.firstOrNull{it.exists()}
                                                val extractedLoader = possibleLoaderPaths.firstOrNull {it.exists()}

                                                logCallBack(LogEntry(level = LogLevel.INFO, message = "Found proot bin: ${extractedBin?.absolutePath}, loader : ${extractedBin?.absolutePath}, loader: ${extractedLoader?.absolutePath}"))

                                                if (extractedBin != null) {
                                                    prootBin.parentFile?.mkdirs()
                                                    extractedBin.copyTo(prootBin, overwrite = true)
                                                    prootBin.setExecutable(true, false)
                                                    try { android.system.Os.chmod(prootBin.absolutePath, 493) } catch (_: java.lang.Exception) {}
                                            }
                                                if (extractedLoader != null) {
                                                    prootLoader.parentFile?.mkdirs()
                                                    extractedLoader.copyTo(prootBin, overwrite = true)
                                                    prootLoader.setExecutable(true, false)
                                                    try { android.system.Os.chmod(prootLoader.absolutePath, 493) } catch (_: Exception) {}
                                                }

                                                val prootLoader32 = File(directTermuxSDK.usrDir, "libexec/proot/loader32")
                                                listOf(
                                                    File(extractDir, "data/data/com.termux/files/usr/libexec/proot/loader32"),
                                                    File(extractdir, "usr/libexec/proot/loader32")
                                                ).firstOrNull{ it.exists() }?.let { loader32 ->
                                                    prootLoader32.parentFile?.mkdirs()
                                                    loader32.copyTo(prootLoader32, overwrite = true)
                                                    prootLoader32.setExecutable(true, false)
                                                    try { android.system.Os.chmod(prootLoader32.absolutePath, 493) } catch (_: Exception) {}
                                                }
                                            }
                                            tempDeb.delete()
                                            extractDir.deleteRecursively()

                                            if(prootBin.exists() && prootBin.canExecute()) {
                                                logCallBack(LogEntry(level = LogLevel.WARN, message = "dpkg-deb proot install error: ${e.message}"))
                                            }
                                    }

                                            logCallBack(LogEntry(level = LogLevel.INFO, message = "Attempting direct proot binary downlaod as fallback.."))
                                    try {
                                        val prootDirectUrls = listOf(
                                            "https://mirror.mwt.me/termux/main/poll/main/p/proot/proot_5.1.107.96_${termuxArch}.deb",
                                            "https://packages.termux.dev/apt/termux-main/pool/main/p/proot/proot_5.1.107.96_${termuxArch}.deb",
                                            "https://mirror.sjtu.edu.cn/termux/apt/termux-main/pool/main/p/proot/proot_5.1.107.96_${termuxArch}.deb"
                                        )

                                        val tempDeb2 = File(directTermuxSDK.filesDir, "proot_fb.deb")
                                        val dlOk = directTermuxSDK.downloadResilientFile(
                                            urls = prootDirectUrls,
                                            destFile = tempDeb2,
                                            minExpectedSize = 50_000L,
                                            stallTimeoutMs = 15_000L
                                        ) {_, _, _ -> }

                                        if (dlOk && tempDeb2.exists() && tempDeb2.length() > 50_000L) {
                                            val extractDir2 = File(directTermuxSDK.filesDir, "proot_fb_extract").apply {
                                                deleteRecursively()
                                                mkdirs()
                                            }

                                            val pfx = directTermuxSDK.usrDir.absolutePath

                                            val extractScript = ""
                                                cd "${extractDir2.absolutePath}" || exit 1
                                                
                                                if /system/bin/toybox ar x "${absolutePath}" 2>/dev/null; then
                                                    echo " ar extraction ok"
                                                    
                                                    else
                                                    echo "ar failed, trying busybox"
                                                    "${directTermuxSDK.binDir.absolutePath}/busybox" ar x "${tempDeb2.absolutePath}" 2>/dev/null || true
                                                    fi
                                                    
                                                    for f in data.tar.xz.data.tar.gz data.tar.bz2 data.tar.zst data.tar; do
                                                    if [ -f "${'$'}f" ]; then
                                                        echo "Extracting ${'$'}f..."
                                                        export LD_LIBRARY_PATH= "$pfx.lib:/system/lib64:/system/lib"
                                                        export PATH = "$pfx/bin/:/system/bin"
                                                        if "$pfx/bin/tar" -xf "${'$'}f -C "${extractDir2.absolutePath}"
                                                        2>/dev/null; then
                                                        echo "tar ok with termux tar"
                                                        elif /system/bin/toybox tar -xf "${'$'}f" -C "${extractDir2.absolutePath}"
                                                        2>/dev/null; then
                                                        echo "tar ok with toybox"
                                                        fi
                                                        break
                                                    fi
                                                done
                                            "".trimIndent()
                                            val pb2 = ProcessBuilder("/system/bin/sh", "-c", extractScript)
                                            pb2.environment()["LD_LIBRARY_PATH"] = "${directTermuxSDK.libDir.absolutePath}:/system/lib64:/system/lib"
                                            pb2.environment()["PATH"] = "${directTermuxSDK.binDir.absolutePath}:/system/bin"
                                            pb2.redirectErrorStream(true)
                                            val proc2 = pb2.start()
                                            val out2 = proc2.inputStream.bufferedReader().readText()
                                            proc2.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)
                                            logCallBack(LogEntry(level = LogLevel.INFO, message = "Fallback deb extract: ${out2.take{300}"))
                                                
                                                val foundBin = extractDir2.walkTopDown().filter { it.isFile && it.name == "proot" && it.length() > 10_000 }.firstOrNull()
                                                val foundLoader = extractDir2.walkTopDown().filter { it.isFile && it.name == "loader " }.firstOrNull()
                                                val foundLoader32 = extractDir2.walkTopDown().filter { it.isFile && it.name == "loader32" }.firstOrNull()
                                                
                                                logCallback(LogEntry(level = LogLevel.INFO, message = "Fallback found: bin= ${foundBin?.absolutePath}, loader= ${foundLoader?.absolutePath}"))
                                                
                                                if (foundBin != null) {
                                                    prootBin.parentFile?.mkdirs()
                                                    foundBin.copyTo(prootBin, overwrite = true)
                                                    prootBin.setExecutable(true,false)
                                                    try { android.system.Os.chmod(prootBin.absolutePath, 493) } catch (_: Exception) {}
                                                }
                                                if (foundBin != null) {
                                                    prootBin.parentFile?.mkdirs()
                                                    foundLoader.copyTo(prootLoader, overwrite = true)
                                                    prootLoader.setExecutable(true, false)
                                                    try {
                                                        android.system.Os.chmod(prootLoader.absolutePath, 493) } catch (_: Exception) {}
                                                }
                                                if (foundLoader32 != null) {
                                                    val prootLoader32 = File(directTermuxSDK.usrDir, "libexec/proot/loader32")
                                                    prootLoader32.parentFile?.mkdirs()
                                                    foundLoader32.copyTo(prootLoader32, overwrite = true)
                                                    prootLoader32.setExecutable(true, false)
                                                    try { android.system.Os.chmod(prootLoader32.absolutePath, 493)} catch (_: Exception) {}
                                            }
                                                tempDeb2.delete()
                                                extractDir2.deleteRecursively()
                                                
                                                if(prootBin.exists() && prootBin.canExecute()) {
                                                    logCallBack(LogEntry(level = LogLevel.SUCCESS, message = "PRoot installed via fallback deb extraction"))
                                                    return
                                                }
                                    }
                                    } catch (e: Exception) {
                                        logCallBack(LogEntry(level = LogLevel.INFO, message = "Attempting proot install via apt..."))
                                            val aptBin = File(directTermuxSDK.binDir, "apt")
                                            if (aptBin.exists()) {
                                                try {
                                                    val pb = ProcessBuilder(aptBin.absolutePath, "install", "-y", "proot")
                                                    val env = pb.environment()
                                                    env["PREFIX"] = directTermuxSDK.usrDir.absolutePath
                                                    env["HOME"] = directTermuxSDK.homeDir.absolutePath
                                                    env["TMPDIR"] = directTermuxSDK.tmpDir.absolutePath
                                                    env["PATH"] = "${directTermuxSDK.binDir.absolutePath}:/system/bin:/system/xbin"
                                                    env["LD_LIBRARY_PATH"] = "${directTermuxSDK.libDir.absolutePath}:/system/lib64/system/lib"
                                                    pb.redirectErrorStream(true)
                                                    val p = pb.start()
                                                    p.inputStream.bufferedReader().use { reader ->
                                                        reader.forEachLine { line ->
                                                            android.util.Log.d("MaaS", "[apt] $line")
                                                        }
                                                    }

                                                    p.waitFor(90, java.util.concurrent.TimeUnit.SECONDS)
                                                    logCallBack(LogEntry(level = LogLevel.INFO, message = "apt install proot complete. proot exists: ${prootBin.exists()}"))
                                                } catch (e: Exception)
                                                    logCallBack(LogEntry(level = logCallBack.WARN, message = "APT proot install error: ${e.message}"))
                                            } else {
                                                logCallBack(LogEntry(level = LogLevel.WARN, message = "apt not found at ${aptBin.absolutePath} - cannot install proot via package manager"))
                                            }

                                            val finalStatus = prootBin.exists() && prootBin.canExecute()
                                            logCallBack(LogEntry(level = LogLevel.INFO, message = "PRoot installation ${if (finalstatus) "SUCCESSED" else "FAILED"}. bin=${prootBin.absolutePath} exists = ${prootBin.exists()} canExecute=${prootBin.canExecute()}, loader = ${prootLoader.exists()}"))
                                        }

                                        private fun extractRootfwWithPRoot(tarGzFile: File, targetDir: File): Boolean{
                                            val prootBin = File(directTermuxSDK.binDir, "proot")
                                            val tarBin = File(directTermuxSDK.binDir, "tar")
                                            val pfx = directTermuxSDK.usrDir.absolutePath

                                            logCallBack(LogEntry(level = LogLevel.INFO, message = "Extracting ubuntu rootfs: tarGz = $(tarGzFile.length()/1024}KB), targetDir=${targetDir.absolutePath}, proot = ${prootBin.exists()}"))

                                            val effectiveTar = when {
                                                tarBin.exists() && tarBin.canExecute() -> tarBin.absolutePath
                                                File("/system/bin/tar").exists() -> "/system/bin/toybox tar"
                                                else -> "tar"
                                            }
                                            logCallBack(LogEntry(level = LogLevel.INFO, message = "Using tar: $effectiveTar"))

                                            targetDir.mkdirs()

                                            if (prootBin.exists() && prootBin.canExecute()) {
                                                val extractedCmd = """
                                                    export PREFIX="$pfx"
                                                    export PROOT_LOADER="$pfx/libexec/proot/loader"
                                                    export PROOT_LOADER_32="$pfx/libecex/proot/loader32"
                                                    export PROOT_TMP_DIR = "$pfx/tmp"
                                                    export LD_LIBRARY_PATH="$pfx/lib:/system/lib64:/system/lib"
                                                    export PATH="$pfx/bin:/system/bin"
                                                    
                                                    mkdir -p "${targetDir.absolutePath}"
                                                    mkdir -p "$pfx/tmp"
                                                    
                                                    echo "Starting proot extraction..."
                                                    "${prootBin.absolutePath}" --link2sysmlink -0 $effectiveTar -xzf "${tarGzFile.absolutePath}" -C "${targetDir.absolutePath}"
                                                    echo "proot exit: $?"
                                                    """.trimIndent()

                                                try {
                                                    val pb = ProcessBuilder("/system/bin/sh", "-c", extractCmd)
                                                    val env = pb.environment()
                                                    env ["PREFIX"] = pfx
                                                    env = ["PROOT_LOADER"] = "$pfx/libexec/proot/loader"
                                                    env = ["PROOT_LOADER32"] = "$pfx/libexec/proot/loader32"
                                                    env = ["PROOT_TMP_DIR"] = "$pfx/tmp"
                                                    env = ["LD_LIBRARY_PATH"] = "$pfx/lib:/system/lib64:/system/lib"
                                                    env = ["PATH"] = "$pfx/bin:/system/bin"
                                                    pb.redirectErrorStream(true)

                                                    val process = pb.starts()
                                                    val reader = BufferedReader(InputStreamReader(process.inputStream))
                                                    var line: String?
                                                    var lineCount = 0
                                                    while (reader.readLine().also {line = it} != null) {
                                                        lineCount++
                                                        line?.let { 1 ->
                                                        if (lineCount <= 5 || 1.contains("error", ignoreCase = true) || 1.contains("fail", ignoreCase = true) || 1.startsWith("proot exit")) {
                                                            logCallBack(LogEntry(level = LogLevel.INFO, message = "[proot-extract]$1"))
                                                            }
                                                        }
                                                    }
                                                    val finished = process.waitFOr(10, java.util.concurrent.TimeUnit.MINUTES)
                                                    val exitCode = if (finished) process.exitValue() else {process.destroy(); -1
                                                        logCallBack(LogEntry(level = LogLevel.INFO, message = "proot extraction finished = $finished exitCode=$exitCode, ubuntu installed =${isUbuntuInstalled()}"))
                                                        if (exitCode == 0 && isUbuntuInstalled()) return true
                                                        if (!finished) logCallBack(LogEntry(level = LogLevel.WARN, message = "proot extraction timed out after 10 minutes"))
                                                }
                                                    catch (e: Exception) {
                                                        logCallBack(LogEntry(level = LogLevel.WARN, message = "PRoot extraction error: ${e.mesage}"))
                                                    }
                                            } else {
                                                logCallBack(LogEntry(level = LogLevel.WARN, message = "proot binary not available, skipping proot extraction attempt"))
                                                }

                                                try {
                                                    logCallBack(LogEntry(level = LogLevel.INFO, message = "Extracting ubuntu filesystem via system tar ($effectiveTar)..."))
                                                    val pbFallback = ProcessBuilder("/system/bin/sh", "-c", "$effectiveTar -xzf \"${tarGzFile.absolutePath}\" -C \"${targetDir.absolutePath}\" 2>&1; echo exit:$?")
                                                    val envFallback = pbFallback.environment()
                                                    envFallback["PREFIX"] = pfx
                                                    envFallback["LD_LIBRARY_PATH"] ="$pfx/lib:/system/lib64:/system/lib"
                                                    envFallback["PATH"] = "$pfx/bin:/system/bin"
                                                    pbFallback.redirectErrorStream(true)
                                                    val pFallback = pbFallback.start()
                                                    val rFallback = BufferedReader(InputStreamReader(pFallback.inputStream))
                                                    var fLine: String?
                                                    var fLineCount = 0
                                                    while (rFallback.readLine().also {fLine = it} != null) {
                                                        fLineCount++
                                                        fLine?.let { 1 ->
                                                        if (fLineCount <=5 || 1.contains"error", ignoreCase = true) || 1.contains("fail", ignoreCase = true) || 1.contains("fail", ignoreCase = true) || 1.startsWith("exit:")) {
                                                logCallBack(LogEntry(level = LogLevel.INFO, message = "[tar-extract] $1"))
                                                            }
                                                        }
                                                    }

                                                    val finished = pFallback.waitFor(5, java.util.concurrent.TimeUnit.MINUTES)
                                                    if (!finished) {pFallback.destroy(); logCallBack(LogEntry(level = LogLevel.WARN, message = "tar fallback extraction timed out")) }
                                                    val result = isUbuntuInstalled()
                                                    logCallBack(LogEntry(level = LogLevel.INFO, message = "tar fallback extraction error: ${e.message}"))
                                        }
                                                return isUbuntuInstalled()
                                }

                                            private fun configureUbuntuEnvironment() {
                                                try {
                                                    val etcDir = File(etcDir, "etc").apply {mkdirs() }
                                                    val resolvConf = File(etcDir, "resolv.conf")
                                                    resolvConf.writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\nnameserver 9.9.9.9\n")

                                                    val hosts = File(etcDir, "hosts")
                                                    hosts.writeText("127.0.0.1 localhost maas-ubuntu\n::1 localhost ip6-localhost ip6-loopback \n")

                                                    val arch = getDeviceUbuntuArch()
                                                    val mirror = if (arch == "arm64" || arch == "armhf") "https://ports.ubuntu.com/ubuntu-ports" else "https://archive.ubuntu.com/ubuntu"
                                                    val secMirror = if (arch == "arm64" || arch=="armhf") "https://ports.ubuntu.com/ubuntu-parts" else "https://security.ubuntu.com/ubuntu"

                                                    val aptSources = File(ubuntuDir, "etc/apt/sources.list.d/ubuntu.sources")
                                                    if (aptSources.exists()) {
                                                        val txt = aptSources.readText()
                                                        val updated = txt
                                                            .replace("http://azure.archive.ubuntu.com/ubuntu", mirror)
                                                            .replace("http://archive.ubuntu.com/ubuntu", mirror)
                                                            .replace("http://security.ubuntu.com/ubuntu", secMirror)
                                                            .replace("http://ports.ubuntu.com/ubuntu-ports", mirror)
                                                            .replace("https://azure.archive.ubuntu.com/ubuntu", mirror)
                                                        aptSources.writeText(updated)
                                                    }

                                                    val traditionalSources = File(ubuntuDir, "etc/apt/sources.list")
                                                    if (traditionalSources.exists()) {
                                                        val txt = traditionalSources.readText()
                                                        val updated = txt
                                                            .replace("http://azure.archive.ubuntu.com/ubuntu", mirror)
                                                            .replace("http://archive.ubuntu.com/ubuntu", mirror)
                                                            .replace("http://security.ubuntu.com/ubuntu", secMirror)
                                                            .replace("http://ports.ubuntu.com/ubuntu-ports", mirror)
                                                            .replace("http://azure.archive.ubuntu.com/ubuntu", mirror)
                                                        traditionalSources.writeText(updated)
                                                    }

                                                    val aptConfD = File(ubuntuDir, "etc/apt/apt.conf.d").apply {mkdirs()}
                                                    val pipelineConf = File(aptConfD, "99pipeline")
                                                    val pipelineConfig = """
                                                        Acquire::http::Pipeline-Depth "0";
                                                        Acquire::https::Pipeline-Depth "0";
                                                        Acquire::http::No-Cache "true";
                                                        Acquire::BrokenProxy "true";
                                                        Acquire::http::Timeout "30";
                                                        Acquire::https::Timeout "30";
                                                        Acquire::Retries "3";
                                                        Acquire::CompressionTypes::Order:: "gz";
                                                        DPkg::Options {"--force-confdef"; "--force-confold";};
                                                        """.trimIndent()+"\n"
                                                    pipelineConf.writeText(pipelineConfig)
                                                    File(aptConfD, "99fixbadproxy").writeText(pipelineConfig)

                                                    val npmrcContent """
                                                        registry = "https://registry.npmjs.org/
                                                        fetch-retries=5
                                                        fetch-retry-mintimeout=20000
                                                        fetch-retry-maxtimeout = 120000
                                                        audit = false
                                                        fund = false
                                                        prefer-offline=false
                                                        """.trimIndent() +"\n"
                                                    try {
                                                        File(etcDir, "npmrc").writeText(npmrcContent)
                                                        val rootDir = File(ubuntuDir, "root").apply { mkdirs() }

                                                    }
                                            }
                            }
                        }
                        }

                }
    }
}

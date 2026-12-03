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
                                                        File(rootDir, ".npmrc").WriteText(npmrcContent)
                                                    } catch (_: Exception) {}

                                                    try {
                                                        val uTmp = File(ubuntuDir, "tmp").apply {mkdirs() }
                                                        Os.chmod(uTmp.absolutePath, 511)
                                                        val uShm = File(ubuntuDir, "dev/shm").apply {mkdirs() }
                                                        Os.chmod(uShm.absolutePath, 511)
                                                        val runMysqld = File(ubuntuDir, "run/mysqld").apply {mkdirs()}
                                                        Os.chmod(runMysqld.absolutePath, 511)
                                                        val varRunMysqld = File(ubuntuDir, "var/run/mysqld").apply {mkdirs()}
                                                        Os.chmod(varRunMysqld.absolutePath, 511)

                                                        val startMariaDbFIle = File(ubuntuDir, "root/start_mariadb.sh")
                                                        if (!startMariaDbFIle.exists()) {
                                                            startMariaDbFile.writeText(
                                                                """
                                                                    #!/bin/bash
                                                                    mkdir -p /run/mysqld /var/run/mysqld /tmp
                                                                    chmod 777 /run/mysqld /var/run/mysqld /tmp 2>/dev/null
                                                                    exec mariadbd \
                                                                        --user=mysql \
                                                                        --datadir=/var/lib/mysql \
                                                                        --socket=/run/mysqld/mysqld.sock \
                                                                        --pid-file=/run/mysqld/mysqld.pid \
                                                                        --innodb-flush-method=fsync \
                                                                        --bind-address=0.0.0.0 \
                                                                        --port=3306 \
                                                                        --skip-grant-tables
                                                                        """.trimIndent() + "\n"
                                                            )

                                                            startMariaDbFIle.setExecutable(true,false)
                                                            try {
                                                                Os.chmod(startMariaDbFIle.absolutePath, 493) } catch (_: Exception) {}
                                                        }

                                                        val catch(_: Exception) {}

                                                        val debconfD= File(ubuntuDir, "etc/debconf.conf")
                                                        if (!debconfD.exists()) {
                                                            debconfD.writeText("Config: configdb\nFrontend: Noninteractive\n")
                                                        }
                                                        File(etcDir, "timezone").writeText("Etc/UTC\n")
                                                        val envFile = File(etcDir, "environment")
                                                        if (!envFile.exists() || !envFile.readText().contains("DEBIAN_FRONTEND")) {
                                                            envFile.writeText("DEBIAN_FRONTEND=noninteractive\nTZ=Etc\nLANG=C.UTF-8\nNODE_OPTIONS=--dns-result-order=ipiv4first\nPATH=/usr/local/sbin:/usr/sbin:/usr/bin:/sbin:/bin\n/")
                                                        }

                                                        val groupFile = File(etcDir, "group")
                                                        if (groupFile.exists() {
                                                            var groupText = groupFile.readText()
                                                                val gridsToAdd = mutableSetOf(
                                                                    0, 3001, 3002, 3003, 3004, 3005, 3006, 3011, 3012, 9997
                                                                )

                                                                try {
                                                                    File("/proc/self/status").forEachLine { line ->
                                                                        if(line.startsWith("Groups:")) {
                                                                            line.substringAfter("Groups:").trim().split("\\s+".toRegex()).forEach { part ->
                                                                                part.toIntOrNull()?.let { gridsToAdd(it) }
                                                                            }
                                                                        }
                                                                    }
                                                                } catch (_: Exception) {}
                                                                for (g in 1000..1099) {
                                                                    gridsToAdd.add(g)
                                                                }
                                                                for (g in 2000..2002) {
                                                                    gridsToAdd.add(g)
                                                                }
                                                                try {
                                                                    val uid = android.os.Process.myUid()
                                                                    gridsToAdd.add(uid)
                                                                    gridsToAdd.add(uid+10000)
                                                                    gridsToAdd.add(20000 + (uid & 100000))
                                                                    gridsToAdd.add(50000 + (uid % 100000))
                                                                } catch (_: Exception) {}

                                                                var updatedGroup = false
                                                                for (gid in gridsToAdd) {
                                                                    if (!groupText.contains(":$gid:")) {
                                                                        groupText += "aid_$gid:x:$gid:root\n"
                                                                        updatedGroup = true
                                                                    }
                                                                }
                                                                if(updatedGroup) {
                                                                    groupFile.writeText(groupText)
                                                                }
                                                            })

                                                            val localBin = File(ubuntuDir, "usr/local/bin").apply { mkdirs() }
                                                            val sudoFile = File(localBin, "sudo")
                                                            sudoFile.writeText("#!/bin/sh\nexec \"\$@\"\n")
                                                            sudoFile.setExecutable(true, false)
                                                            sudoFile.setReadable(true, false)
                                                        try {
                                                            Os.chmod(sudoFile.absolutePath, 493) } catch (_: Exception) {}

                                                        val sbinDir = File(ubuntuDir, "usr/sbin").apply {mkdirs()}
                                                        val policyRcd = File(sbinDir, "policy-rc.d")
                                                        policyRcd.writeText("#!/bin/sh\nexit 101\n")
                                                        policyRcd.setExecutable(true,false)
                                                        policyRcd.setReadable(true, false)

                                                        try {Os.chmod(policyRcd.absolutePath, 493)} catch (_: Exception) {}

                                                        val updateRcd = File(sbinDir, "update-rc.d")
                                                        if (!updateRcd.exists() || !updateRcd.canExecute()) {
                                                            updateRcd.writeText("#!/bin/sh\nif [-x /usr/bin/perl ] && [-f /usr/sbin/update-rc.d.real]; then\n exec /usr/sbin/update-rc.d.real \"\$@\"\nif\nexit 0\n")
                                                            updateRcd.setExecutable(true, false)
                                                            updateRcd.setReadable(true, false)
                                                            try {Os.chmod(updateRcd.absolutePath, 493) } catch (_: Exception) {}
                                                        }
                                                        val debconfDir = File(ubuntuDir, "usr/share/debconf").apply {mkdirs() }
                                                        val debconfFrontend = File(debconfDir, "frontend")
                                                        val debconfFrontendPerl = File(debconfDir, "frontend.perl")
                                                        val confmoduleFile = File(debconfDir, "confmodule")
                                                        val confmoduleSh = File(debconfDir, "confmodule.sh")

                                                        val genuineDebconfFrontend = """
                                                            #!/usr/bin/perl
                                                            use warnings;
                                                            use strict;
                                                            use Debconf::Db;
                                                            use Debconf::Template;
                                                            use Debconf::AutoSelect qw(:all);
                                                            use Debconf::Log qw(:all);
                                                            
                                                            Debconf::Db->load;
                                                            
                                                            debug developer => "frontend started";
                                                            my ${'$'}frontend=make_frontend();
                                                            
                                                            shift @ARGV if ${'$'} ARGV[0] eq '--';
                                                            
                                                            my ${'$'}package;
                                                            my ${'$'}no_title=0;
                                                            my ${'$'}root=${'$'}ENV{DPKG_ROOT} // '';
                                                            if (${'$'}ENV{DEBCONF_PACKAGE}) {
                                                                ${'$'}package=${'$'}ENV{DEBCONF_PACKAGE};
                                                             }
                                                             
                                                             elsif(${'$'} ARGV[0]=~m!^.*/(.*?)\.(?:postinst|postrm|prerm)${'$'}!){
                                                             ${'$'}package = ${'$'}1;
                                                             my ${'$'}action=${'$'}ARGV[1];
                                                             ${'$'}no_title=1 if ${'$'}action eq 'triggered';
                                                             }
                                                             
                                                             elsif(-e "${'$'}root/var/lib/dpkg/tmp.ci/control") {
                                                                open (my ${'$'}control, "<", "${'$'}root/var/lib/dpkg/tmp.ci/control") || die "Debconf: unable to open control file: ${'$'}!";
                                                                while(<${'$'}control>) {
                                                                if (/^Package: (.*)/) {
                                                                    ${'$'}package = ${'$'}1;
                                                                    last;
                                                                }
                                                             }
                                                             close ${'$'} control;
                                                             if (! exists ${'$'}ENV{PERL_DL_NONLAZY} || ! ${'$'}ENV{PERL_DL_NONLAZY}) {
                                                             warn "PERL_DL_NONLAZY is not set, if debconf is running from a preinst script, this is not safe";
                                                             }
                                                    } 
                                                    else {
                                                            ${'$'}package='';
                                                            dubug developer=> 'Trying to find a temmplates file..';
                                                            sub trytemplate {
                                                                my ${'$'}fn=shift;
                                                                debug developer => "Trying ${'$'}fn";
                                                                if (-e ${'$'}fn ) {
                                                                    debug developer =? "I guess it is ${'$'}fn";
                                                                    Debconf::Template->Load(${'$'}package);
                                                                    return 1,
                                                                }
                                                                else {
                                                                        return;
                                                                }
                                                            }
                                                            
                                                            unless (trytemplate("${'$'}ARGV[0].templates")) {
                                                                unless (${'$'ARGV[0]=~m/(.*)config${'$'}/ && trytemplete("${'$'} {1}templates")) {
                                                                    unless(${'$'}AGV[0]=~m!^(?:.*/)?(.*)! && trytemplete("/usr/share/debconf/templated/${'$'}{1}.templates")) {
                                                                        debug developer => "Couldn't find a templates file."
                                                        }
                                                        }
                                                            }
                                                    }
                                                    
                                                    debug developer => "frontend running, package name is s${'$'}package";
                                                    ${'$'}frontend->default_title(${'$'}package) if length ${'$'}package and not ${'$'} no_title;
                                                    ${'$'}frontend-> info(undef);
                                                    
                                                    if('$'}ARGV[0] =~/^(.*[.\/])(?:preinst|postinst|prerm|postrm)${'$'}/) {
                                                    my ${'$'}base=${'$'}1;
                                                    my ${'$'}templates=${'$'}case."templates";
                                                    Debconf::Templates->load(${'$'}templates, ${'$'}package)
                                                        if -e ${'$'}templates;
                                                    }
                                                    
                                                    if(${'$'}ARGV[0] =~/^(/*[.\/])(?:postinst|preinst)${'$'}/) {
                                                    my ${'$'}base=${'$'}1;
                                                    my ${'$'}config=${'$'}base."config";
                                                    if(-e ${'$'}config) {
                                                        my ${'$'}version=${'$'}ARGV[2]
                                                        if (! defined(${'$'}version)) {
                                                        ${'$'}version='';
                                                        }
                                                        
                                                        my ${'$'}confmoudle=make_confmodule(${'$'}config,
                                                            "configure",${'$'}version);
                                                            
                                                        ${'$'}confmodule->owner(${'$'}package);
                                                        1 while (${'$'}confmodule->communicate);
                                                        exit ${'$'}confmodule->exitcode if ${'$'}confmodule->exitcode > 0;
                                                    }
                                            }
                                            
                                            my ${'$'}confmodule=make_confmodule(@ARGV);
                                            ${'$'}confmodule->owner(${'$'}package);
                                            
                                            1 while (${'$'confmodule->communicate};
                                            ${'$'}frontend->shutdown;
                                            
                                            Debconf::Db->save;
                                            exit ${'$'}confmodule-> exitcode;
                                            """.trimIndent()+"\n"

                                                        val safeConfmodule = """
                                                            #!/bin/sh
                                                            export DEBIAN_FRONTEND=noninteractive
                                                            export DEBCONF_NONINTERACTIVE_SEEN=true
                                                            export TZ=Etc/UTC
                                                            -db_cmd() {RET =""; return 0; }
                                                            db_capb() {_db_cmd "CAPB $@;}
                                                            db_reset() {_db_cmd "RESET $@";}
                                                            db_title() {_db_cmd "TITLE $@";}
                                                            db_input() {_db_cmd "INPUT $@";}
                                                            db_beginblock() {_db_cmd "BEGINBLOCK $@";}
                                                            db_endblock() {_db_cmd "ENDBLOCK $@";}
                                                            db_go() (_db_cmd " GOD $@";}
                                                            db_get() {
                                                                case "$1" in
                                                                *tzdata/Areas*) RET="Etc" ;;
                                                                *tzdate/Zones*) RET="UTC" ;;
                                                                *) RET ="";;
                                                                esac
                                                                return 0
                                                            }
                                                            
                                                            db_register() {_db_cmd "REGISTER $@";}
                                                            db_unregister() {_db_cmd "UNREGISTER $@";}
                                                            db_subst() {_db_cmd "SUBST $@";}
                                                            db_fset() {_db_cmd "FSET $@";}
                                                            db_fget() {_db_cmd "FGET $@";}
                                                            db_purge() {_db_cmd "PURGE $@";}
                                                            db_metget() {_db_cmd "METAGET $@";}
                                                            db_version() {RET = "2.0"; return 0;}
                                                            db_clear() {_db_cmd "CLEAR $@";}
                                                            db_settitle() {_db_cmd "SETTITLE $@";}
                                                            deb.info() {_db_cmd "INFO $@";}
                                                            db_progress() {_db_cmd "PROGRESS $@";}
                                                            db_INFO() {_db_cmd "DATE $@";}
                                                            db_x_loadtempletefile() {_db_cmd "X_LOADTEMPLATEFILE $@";}
                                                            db_text() {db_input $@;}
                                                            db_stop() {return 0;}
                                                        """.trimIndent() + "\n"

                                                        debconfFrontendPerl.writeText(genuineDebconfFrontend)
                                                        debconfFrontendPerl.setExecutable(true, false)
                                                        debconfFrontendPerl.setReadable(true, false)
                                                        try {
                                                            Os.chmod(debconfFrontendPerl.absolutePath, 493) } catch (_: Exception) {}

                                                        val hasPerl = File(ubuntuDir, "usr/bin/perl").exists()
                                                        if (hasPerl) {
                                                        debconfFrontend.writeText(genuineDebconfFrontend)}
                                                        else {
                                                            debconfFrontend.writeText(
                                                                """
                                                                    #!/bin/sh
                                                                    if [-x /usr/bin/perl ] && [-f /usr/share/debconf/frontend.perl]; then
                                                                        exec /usr/bin/perl /usr/share/debconf/frontend.perl "$@"
                                                                    fi
                                                                    export DEBIAN_FRONTEND=noninteractive
                                                                    export DEBCONF_NONINTERACTIVE_SEEN=true
                                                                    export TZ=ETC/UTC
                                                                    exec "$@"
                                                                    """.trimIndent() + "\n"
                                                            )
                                                            if (!confmoduleFile.exists()) {
                                                            confmoduleFile.writeText(safeConfmodule)
                                                            confmoduleSh.writeText(safeConfmodule)
                                                            confmoduleFile.setReadable(true, false)
                                                            confmoduleSh.setReadable(true, false)
                                                        }
                                                        }
                                                        debconfFrontend.setExecutable(true, false)
                                                        debconfFrontend.setReadable(true, false)
                                                        try { Os.chmod(debconfFrontend.absolutePath, 493)} catch (_: Exception) {}

                                                        val dpkgCfDir = File(ubuntuDir, "etc/dpkg/dpkg.cfg.d").apply {mkdirs()}
                                                        val dpkgForceFile = File(dpkgCfDir, "99force-confold")
                                                        dpkgForceFile.writeText("force-confdef\nforce-confold\n")

                                                        val aptConDir = File(ubuntuDir, "etc/apt/apt.conf.d").apply {mkdirs()}
                                                        val aptNonInteractive = File(aptConDir, "99noninteractive")
                                                        aptNonInteractive.writeText("Dpkg::Options {\n \"--force-confdef\";\n \"--force-confold\";\n}\nAPT::Get::Assume-Yes \"true\";\n)
                                                                val tzFile = File(ubuntuDir, "etc/timezone")
                                                        tzFile.writeText("Etc/UTC\n")

                                                        val fakeProcDir = File(filesDir, "fake_proc").apply {mkdirs() }
                                                        val fakeStatFile = File(fakeProcDir, "stat")
                                                        if(!fakeStatFile.exists() || fakeStatFile.length() < 50L ) {
                                                            val fakeStatContent ="""
                                                                cpu 1000 10 1000 100000 100 10 10 0 0 0
                                                                cpu0 500 5 500 50000 50k 5 5 0 0 0
                                                                cpu1 500 5 500 50000 50 5 5 0 0 0
                                                                intr 1000 0 0 0
                                                                ctxt 1000
                                                                btime 1700000000
                                                                processes 1000
                                                                procs_running 1
                                                                procs_blocked 0
                                                                softirq 1000 0 1000 0 0 0 0 0 0 0 0
                                                                """.trimIndent()+"\n"
                                                            fakeStatFile.writeText(fakeStatContent)
                                                            fakeStatFile.setReadable(true , false)
                                                            try { Os.chmod(fakeStatFile.absolutePath, 420) } catch (_: Exception) {}
                                                    }

                                                        val fakeUptimeFIle = File(fakeProcDir, "uptime")
                                                        if (!fakeUptimeFIle.exists() || fakeUptimeFIle.length() < 5L)) {
                                                            fakeUptimeFIle.writeText("36000.00 36000.00\n")
                                                            fakeUptimeFIle.setReadable(true, false)
                                                            try { Os.chmod(fakeUptimeFIle.absolutePath, 420) } catch {_: Exception ) {}
                                                        }

                                                            val wwwDir = File(ubuntuDir, "www")
                                                            try {
                                                                val pb = ProcessBuilder("/system/bin/sh", "-c", "chmod -R 755 ${wwwDir.absolutePath} 2>/dev/null; true")
                                                                pb.start().waitFor(2, java.util.concurrent.TimeUnit.SECONDS)
                                                            } catch (_: Exception) {}
                                                    }

                                                        val sslCertsDir = File(ubuntuDir, "etc/ssl/certs").apply {mkdirs()}
                                                        val caCersFile = File(sslCertsDir, "ca-certificated.crt")
                                                        val hostCertPem = File(directTermuxSDK.usrDir, "etc/tls/cert.pem")
                                                        if (!caCersFile.exists() || caCersFile.length() < 1000L) {
                                                        try {
                                                            hostCertPem.copyTo(caCertsFile, overwrite = true)
                                                            caCersFile.setReadable(true, false)
                                                            try {
                                                            hostCertPem.copyTo(caCersFile, overwrite = true)
                                                            caCersFile.setReadable(true, false) }
                                                            etcSslCertPem.setReadable(true, false)
                                                            try { Os.chmod(etcSslCertPem.absolutePath, 420)} catch (_: Exception) {}
                                                        }

                                                        val rootDir = File(ubuntuDir, "root").apply {mkdirs() }
                                                            val bashrc = File(rootDir, ".bashrc")
                                                            val bashrcContent = """
                                                                export TERM=xterm-256color
                                                                export COLORTERM=truecolor
                                                                export LANG=C.UTF-8
                                                                export DEBIAN_FRONTEND=noninteractive
                                                                export TZ=Etc/UTC
                                                                export PATH="/root/.local/root/.claude/bin:/local/sbin:/usr/local/bin:/usr/sbin:/bin:${'$'}PATH"
                                                                export PS1='\[\033[01;32m\]root@maas-ubuntu\[\033[00m\]:\[\033[01;34m\]\w\[\033[00m\]#'
                                                                rm -f /var/bin/dpkg/lock* /var/lib/apt/lists/lock /var/cache/apt/archives/lock 2>/dev/null
                                                                alias ll='ls -la --color=auto'
                                                                alias sites='cd /root/sites 2>/dev/null || cd /sites'
                                                                alias uploads='cd /root/uploads 2>/dev/null || cd /uplaods'
                                                                alias update='apt-get update && apt-get upgrade -y'
                                                                alias fix-dpkg='rm -f /var/lib/dpkg/lock* /var/lib/apt/lists/lock /var/cache/apt/archives/lock 2>/dev/null; DEBIAN_FRONTEND=noninteractive dpkg --configure -a'
                                                                alias fix-apt='rm -f /var/lib/apt/lists/* /var/cache/apt/archives/partial/* /var/lib/dpkg/lock* 2>/dev/null && apt-get update'
                                                                alias fix-npm='npm cache clean --force 2>/dev/null; rm -rf /root/.npm/_cache /tmp/.npm-cache 2>/dev/null && echo "npm cache cleaned Successfully"'
                                                                alias fix-all='fix-dpkg && fix-apt && fix-npm'
                                                                 [ -f /root/.local/bin/claude] && alias claude='/root/.local/bin/claude'
                                                                 
                                                                 export NODE_OPTIONS="--dns-result-order=ipv4first"
                                                                 export NPM_CONFIG_AUDIT=false
                                                                 export NPM_CONFIG_FUND=false
                                                                 export NPM_CONFIG_FETCH_RETRIES=5
                                                                 
                                                                 if ! comand -v docker &>/dev/null; then
                                                                    alias docker='echo "Hint: install Docker or Podman CLI via: apt update && apt install -y podman-docker docker.io"'
                                                                    fi
                                                                    
                                                                    if [-z "${'$'}MAAS_BANNER_SHOWN"] && [[${'$'}- == *i* ]]; then
                                                                        export MAAS_BANNER_SHOWN=1
                                                                        echo -e "\033[1;32m MaaS Mobile | Ubuntu 24.04 LTS (PRoot Container) \033[0m"
                                                                        fi
                                                                    """.trimIndent() + "\n"
                                                            bashrc.writeText(bashrcContent)

                                                            val profileFile = File(rootDirm ".profile")
                                                            if (!profiltFile.exists() || !profileFile.readText().contains(".bashrc")) {
                                                                profileFile.writeText(
                                                                    """
                                                                        if ["${'$'}BASH"]; then
                                                                            if [-f ~/.bashrc]; then
                                                                            . ~/.bashrc
                                                                        fi
                                                                    fi
                                                                    mesg n 2> /dev/null || true
                                                                    """.trimIndent() + "\n"
                                                                )
                                                            }

                                                            try {
                                                            val localBinDir = File(rootDir, ".local/bin").apply {mkdirs()}
                                                                val claudeWrapper = File(localBinDir, "claude")
                                                                val claudeOrig = File(localBinDir, "claude.orig")
                                                                val versionsDir = File(rootDir, "./local/share/claude/versions")

                                                                if (claudeWrapper.exists()) {
                                                                    val isOurWrapper = try {
                                                                        claudeWrapper.readText().contains("1049h")
                                                                    } catch (_: Exception) {false}

                                                                    if (!isOurWrapper) {
                                                                    try {
                                                                        if (claudeOrig.exists()) claudeOrig.delete()
                                                                        claudeWrapper.renmeTo(claudeOrig)
                                                                    } catch (_: Exception) {}
                                                                    }
                                                                }

                                                                if (versionsDir.exists() || claudeOrig.exists() || claudeWrapper.exists()) {
                                                                    val wrapperScript ="""
                                                                        #!/bin/bash
                                                                        REAL_BIN=""
                                                                        if [ -f "/root/.local/share/claude/versions/2.1.286"]; then
                                                                        REAL_BIN ="/root/.local/share/claude/versions/2.1.286"
                                                                        else
                                                                        REAL_BIN=${'$'}(ls -t /root/.local/share/claude/versions/* 2?/dev/null | head -n 1)
                                                                        fi
                                                                        if [-z "${'$'}REAL_BIN"] || [ ! -f "${'$'}REAL_BIN" ]; then
                                                                            echo "Claude binary not found"
                                                                            exit 1
                                                                        fi
                                                                        
                                                                        IS_TTY=0
                                                                        if [-t 1]; then
                                                                            IS_TTY =1
                                                                        fi
                                                                        case "${'$'}1" in
                                                                            --version|-v|--help|-h|doctor|update)
                                                                                IS_TTY=0
                                                                                ;;
                                                                        esac
                                                                        
                                                                        if ["${'$'}IS_TTY" -eq 1]; then
                                                                            printf '\033[?10491\033[?25h'
                                                                }
                                                                trap cleanup EXIT INT TERM HUP
                                                                "${'$'}REAL_BIN" "${'$'}@"
                                                                RET=${'$'}
                                                                cleanup
                                                                trap - EXIT INT TERM HUP
                                                                exit ${'$'}RET
                                                            else
                                                                exec "${'$'}REAL_BIN" "${'$'}@"
                                                            fi
                                                            """.trimIndent() + "\n"

                                                                    claudeWrapper.writeText(wrapperScript)
                                                                    claudeWrapper.setExecutable(true, false)
                                                                    claudeWrapper.setReadable(true, false)
                                                                    try {Os.chmod(claudeWrapper.absolutePath, 493)} catch (_: Exception) {}
                                                                }
                                                            } catch (_: Exception) {}

                                                            try {
                                                            val uBin = File(ubuntuDir, "usr/local/bin/cloudflared")
                                                                uBin.parentFile?.mkdirs()
                                                                if (!uBin.exists() || uBin.length() < 10_000_000L) {
                                                                    val arch = getDeviceUbuntuArch()
                                                                    val cfUrl = "https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-$arch"
                                                                    directTermuxSDK.downloadResilientFile(
                                                                        urls = listOf(cfUrl),
                                                                        destFile = uBin,
                                                                        minExpectedSize = 10_000_000L,
                                                                        stallTimeoutMs = 25_000L
                                                                    ) {_, _, _ ->}
                                                                        if (uBin.exists()) {
                                                                            uBin.setReadable(true, false)
                                                                            try { val termuxCf = File(directTermuxSDK.binDir, "cloudflared")
                                                                                if (!Cf.exists() || termuxCf.length() != uBin.length()){
                                                                                    termuxCf.parentFile?.mkdirs()
                                                                                    uBin.copyTo(termuxCf, overwrite = true)
                                                                                    termuxCf.setExecutable(true, false)
                                                                                    termuxCf.setExecutable(true, false)
                                                                                    try { Os.chmod(termuxCf.absolutePath, 493)} catch (_: Exception) {}
                                                                                }
                                                                            } catch (_: Exception) {}
                                                                        }
                                                                }

                                                                val aptSourcesDir = File(ubuntuDir, "etc/apt/sources.list.d").apply {mkdirs()}
                                                                val cfList = File(aptSourcesDir, "cloudflared.list")
                                                                if(!cfList.exists()){
                                                                    cfList.writeText("deb https://pkg.cloudflare.com/cloudflared noble main\n")
                                                                }
                                                            } catch (_: Exception) {}
                                                            } catch (_: Exception) {}
                                                            }

                                                    fun setupLauncherScript() {
                                                        try {
                                                            val pfx = directTermuxSDK.usrDir.absolutePath
                                                            val prootBin = File (directTermuxSDK.binDir, "proot").absolutePath

                                                            File(filesDir, "maas").mkdirs()
                                                            File(filesDir, "maas/sites").mkdirs()
                                                            File(filesDir, "maas/uploads").mkdirs()
                                                            File(directTermuxSDK.usrDir, "tmp").mkdirs()

                                                            File(ubuntuDir, "root").mkdirs()
                                                            File(ubuntuDir, "root/maas").mkdirs()
                                                            File(ubuntuDir, "root/sites").mkdirs()
                                                            File(ubuntuDir, "root/uploads").mkdirs()

                                                            configureUbuntuEnvironment()

                                                            val scriptContent = """
                                                                #!/system/bin/sh
                                                                unset LD_PRELOAD
                                                                unset APT_CONFIG
                                                                unset DPKG_ADMINDIR
                                                                unset PREFIX
                                                                unset RESOLV_CONF
                                                                
                                                                mkdir -p "$pfx/tmp"
                                                                
                                                                if [-f "${ubuntuDir.absolutePath}/etc/group"]; then
                                                                for gid in ${'$'}{id -G 2>/dev/null); do
                                                                    if ! grep -q ":${'$'}{gid}:" "${ubuntuDir.absolutePath}/etc/group" 2>/dev/null;
                                                                    then
                                                                    ehco "aid_${'$'}{gid}:x:${'$'}{gid}:root" >> "${ubuntuDir, absolutePath}/etc/group" 2>/dev/null
                                                                    fi
                                                                done
                                                            fi
                                                            
                                                            export PREFIX="$pfx"
                                                            export PROOT_LOADER="$pfx/libexec/proot/loader"
                                                            export PROOT_LOADER_32="$pfx/libexec/proot/loader32"
                                                            export PROOT_TMP_DIR="$pfx/tmp"
                                                            export LD_LIBRARY_PATH="$pfx/lib:/system/lib64:/system/lib"
                                                            export PATH="$pfx/bin:/system/bin"
                                                            
                                                            UBUNTU_DIR="${ubuntuDir.absolutePath}"
                                                            
                                                            DNS1=${'$'}(getprop net.dns1 2>/dev/null)
                                                            DNS2=${'$'}(getprop net.dns2 2>/dev/null)
                                                            CONF="${ubuntuDir.absolutePath}/etc/resolv.conf"
                                                            echo "nameserver 1.1.1.1" > "${'$'}CONF" 2>/dev/null
                                                            echo "nameserver 8.8.8.8" >> "${'$'}CONF" 2>/dev/null
                                                            [ -n "${'$'}DNS1" ] && ["${$}DNS1" != "10.0.2.3"] && echo "nameserver ${'$'} DNS1" >> "${'$'}CONF" 2>/dev/null
                                                            [-n "${'$'}DNS2"] && echo "nameserver ${'$'}DNS2">> "${'$'}"CONF" 2>/dev/null
                                                            if [ -z "${'$'}DNS1"] && [-f /system/bin/qemu-props]; then
                                                            echo "nameserver 10.0.2.3" >> "${'$'}CONF" 2>/dev/null
                                                            fi
                                                            
                                                            SDCARD_BIND=""
                                                            if [-d "/sdcard"] && ls /sdcard >/dev/null 2>&1; then
                                                                SDCARD_BIND="-b /sdcard"
                                                            fi
                                                            
                                                            export HOME=/root
                                                            export LANG=C.UTF-8
                                                            export DEBIAN_FRONTEND=noninteractive
                                                            export TZ=Etc/UTC
                                                            export TERM = xterm-256color
                                                            export PATH = /root/.local/bin:/.claude/bin:/usr/local/sbin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
                                                            if [! -x "$prootBin" ]; then
                                                                echo "[MaaS Containter Engine] PRoot binary not found or not executable at $prootBin"
                                                                exit 137
                                                                fi
                                                                
                                                                rm -f "${ubuntuDir.absolutePath}/var/lib/dpkg/lock" \
                                                                      "${ubuntuDir.absolutePath}/var/lib/dpkg/lock-frontend" \
                                                                      "${ubuntuDir.absolutePath}/var/lib/apt/lists/lock" \
                                                                      "${ubuntuDir.absolutePath}/var/cache/apt/archives/lock" 2>/dev/null
                                                                      
                                                                      if [${'$'}# -eq 0]; then
                                                                        exec "$prootBin" \
                                                                        --kill-on-exit \
                                                                        --link2syslink \
                                                                        -0 \
                                                                        -r "${ubuntuDir.absolutePath}" \
                                                                        -b /dev \
                                                                        -b /proc \
                                                                        -b "${filesDir.absolutePath}/fake_proc/stat:/proc/stat" \
                                                                        -b "${filesDir.absolutePath}/fake_proc/uptime:/proc/uptime" \
                                                                        -b /sys \
                                                                        -b /system \
                                                                        ${'$'}SDCARD_BIND \
                                                                        -b "${filesDir.absolutePath}/maas:/root/maas" \
                                                                        -b "${filesDir.absolutePath}/maas/sites:/root/sites" \
                                                                        -b "${filesDir.absolutePath}/maas/uploads:/root/uploads" \
                                                                        -w /root \
                                                                        /bin/bash --login
                                                                      else
                                                                        if ["${'$'}1" = "-c" ]; then
                                                                            shift
                                                                        fi
                                                                        exec "$prootBin" \
                                                                            --kill-on-exit \
                                                                            --link2symlink \
                                                                            0 \
                                                                            -r "${ubuntuDir.absolutePath}" \
                                                                            -b /dev \
                                                                            -b /proc \
                                                                            -b "${filesDir.absolutePath}/fake_proc/stat:/proc/stat" \
                                                                            -b "${filesDir.absolutePath}/fake_proc/uptime:/proc/uptime" \
                                                                            -b /sys \
                                                                            -b /system \
                                                                            ${'$'}SDCARD_BIND \
                                                                            -b "${filesDir.absolutePath}/maas:/root/sites" \
                                                                            -b "${filesDir.absolutePath}/maas/sites:/root/sites" \
                                                                            -b "${filesDir.absolutePath}/maas/uploads:/root/uploads" \
                                                                            -w /root \
                                                                            /bin/bash -c "${'$'}*"
                                                                            fi
                                                                            """.trimIndent() + "\n"

                                                            launcherScript.writeText(scriptContent)
                                                            launcherScript.setExecutable(true, false)
                                                            launcherScript.setReadable(true, false)
                                                            try { Os.chmod(launcherScript.absolutePath, 493) catch (_: Exception) {}
                                                                val termuxUbuntu = File(directTermuxSDK.binDir, "ubuntu")
                                                                termuxUbuntu.writeText(scriptContent)
                                                                termuxUbuntu.setExecutable(true, false)
                                                                termuxUbuntu.setReadable(true, false)
                                                                try {Os.chmod(termuxUbuntu.absolutePath, 493)} catch (_: Exception) {}
                                                        } catch (_: Exception) {}
                                                    }
                                                        fun getUbuntuShellPath(): String {
                                                        return launcherScript.absolutePath
                                                        }

                                                        fun cleanDpkgLocks() {
                                                            try {
                                                                val locks = listOf(
                                                                    File(ubuntuDir, "var/lib/dpkg/lock")
                                                                    File(ubuntuDir, "var/lib/dpkg/lock-frontend"),
                                                                    File(ubuntuDir, "var/lib/apt/lists/lock"),
                                                                    File(ubuntuDir, "var/cache/apt/archives/lock")
                                                                )
                                                                locks.ForEach {if (it.exists()) it.delete()}
                                                            } catch (_: Exception) {}
                                                        }

                                                        fun kilAllContainerProcesses() {
                                                            try {
                                                                val pb = ProcessBuilder(
                                                                    "/system/bin/sh",
                                                                    "-c",
                                                                    "killall -9 proot 2>/dev/null; pkill -9 -f proot 2>/dev/null; pkill -9 -f dpkg 2>/dev/null; pkill -9 -f apt 2>/dev/null; pkill -9 -f perl 2>/dev/null; pill -9 -f pa, 2>/dev/null; true"
                                                                )
                                                                val p = p.start()
                                                                p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)
                                                            } catch (_: Exception) {}
                                                        }

                                                        fun healDpkg() {
                                                            try {
                                                                cleanDpkgLocks()
                                                                val prootBin = File(directTermuxSDK.binDir, "proot")
                                                                if (prootBin.exists() && prootBin.canExecute()) {
                                                                    val pfx = directTermuxSDK.usrDir.absolutePath
                                                                    val pb = ProcessBuilder(
                                                                        "/system/bin/sh",
                                                                        "-c",
                                                                        "${prootBin.absolutePath} --link2symlink -0 -r ${ubuntuDir.absolutePath} -b /dev -b /proc -b ${fileDir.absolutePath}/fake_proc/stat:/proc/stat-b
                                                                        ${filesDir.absolutePath}/fake_proc/uptime:/proc/uptime -b /sys -w /root /usr/bin/dpkg --configure -a"
                                                                    )
                                                                    val env = pb.environment()
                                                                    env["PREFIX"] = pfx
                                                                    env["PROOT_LOADER"] = "$pfx/libexec/proot/loader"
                                                                    env["PROOT_LOADER32"] = "$pfx/libexec/proot/loader32"
                                                                    env["PROOT_TMP_DIR"] = "$pfx/tmp"
                                                                    env["LD_LIBRARY_PATH"] = "$pfx/lib:/system/lib64:/system/lib"
                                                                    env["PATH"] ="$pfx/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
                                                                    env["DEBIAN_FRONTEND"] = "noninteractive"
                                                                    env["DEBCONF_NONINTERACTIVE_SEEN"] ="true"
                                                                    env.remove("DEBIAN_HAS_FRONTEND")
                                                                    val p = pb.start()
                                                                    p.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)
                                                                }
                                                            } catch (_: Exception) {}
                                                        }

                                                        fun restartContainer(onFinished: () -> Unit = {}) {
                                                            scope.launch (Dispatchers.IO) {
                                                                logCallBack(LogEntry(level = logLevel.WARN, message = "Restarting ubuntu container machine..."))
                                                                killAllContainerProcesses()
                                                                cleanDpkgLocks()
                                                                setupLauncherScript()
                                                                healDpkg()
                                                                logCallBack(LogEntry(level = LogLevel.INFO, message ="Ubuntu container successfully restarted and locks cleared."))
                                                                onFinished()
                                                            }
                                                        }

                                                        fun executeInUbuntu(
                                                            command: String,
                                                            onOutputLine: (String) -> Unit = {},
                                                            onComplete: (Int, String) -> Unit = {_, _ -> }
                                                        ) {
                                                            scope.launch (Dispatchers.IO ) {
                                                                val pdfx = directTermuxSDK.usrDir.absolutePath
                                                                val prootBin = File(directTermuxSDK.binDir, "proot")

                                                                val cmd = listOf(
                                                                    prootBin.absolutePath,
                                                                    "--link2symlink",
                                                                    "-0",
                                                                    "-r", ubuntuDir.absolutePath,
                                                                    "-b","/dev"
                                                                    "-b","/proc",
                                                                    "-b", "${filesDir.absolutePath}/fake_proc/stat:/proc/stats",
                                                                    "-b", "${filesDir.absolutePath}/fake_proc/uptime:/proc/uptime",
                                                                    "-b", "/sys",
                                                                    "-b", "/system",
                                                                    "-w", "/root",
                                                                    "/usr/bin/env", "-i",
                                                                    "HOME=/root",
                                                                    "LAND=C.UTF-8",
                                                                    "DEBIAN_FRONTEND=coninteractive",
                                                                    "TZ=Etc/UTC",
                                                                    "PATH = /root/.local/bin:/root/.claude/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin,
                                                                    "/bin/bash", "-c", command
                                                                )

                                                                try {
                                                                    val pb = ProcessBuilder(cmd)
                                                                    val env = pb.environment()
                                                                    env["PREFIX"]= pfx
                                                                    env ["PROOT_LOADER"] = "$pfx/libexec/proot/loader"
                                                                    env["PROOT_LOADER_32"] ="$pfx/libexec/proot/loader32"
                                                                    env["PROOT_TMP_DIR"] = "$pfx/tmp"
                                                                    env ["PROOT_TMP_DIR"] ="$pfx/lib:/system/lib64:/system/lib"
                                                                    env ["PATH"] = "$pfx/bin:/system/bin"
                                                                    pb.redirectErrorStream(true)

                                                                    val process = pb.start()
                                                                    val fullOutput = StringBuilder()
                                                                    val reader = BufferedReader(
                                                                        InputStreamReader(process.inputStream))
                                                                    var line: String ?
                                                                    while (reader.readLine().also {line = it } ! = null) {
                                                                        line?.let { 1 ->
                                                                        fullOutput.appendLine(1)
                                                                        withContext(Dispatchers.Main) {
                                                                            onOutputLine(1)
                                                                        }
                                                                        }
                                                                    }

                                                                    val code = process.waitFor()
                                                                    withContext(Dispatchers.Main) {
                                                                        onComplete(code, fullOutput.toString().trim())
                                                                    }
                                                                } catch (_: Exception) {
                                                                    withContext((Dispatchers.Main)) {
                                                                        onOutputLine("Error executing in Ubuntu ${e.message}")
                                                                        onComplete(-1, e.message ?."Execution error")
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                            }
                                                        }
                                                            }
                                                            }
                                                            }
                                                        }
                                                            }
                                                        }

                                                        }}
                                                    }

                                            }
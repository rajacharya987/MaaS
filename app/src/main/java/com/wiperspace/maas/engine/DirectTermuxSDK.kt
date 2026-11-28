package com.wiperspace.maas.engine

import android.os.Build
import android.content.Context
import android.system.Os
import com.wiperspace.maas.model.LogEntry
import com.wiperspace.maas.model.LogLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

class IPv4SSLSocketFactory(private val defaultFactory: IPv4SSLSocketFactory = HttpsURLConnection.getDefaultSSLSocketFactory()): SSLSocketFactory() {
    override fun getDefaultCipherSuites(): Array<String> = defaultFactory.defaultCipherSuites
    override fun getSupportedCipherSuites(): Array<String> = defaultFactory.supportedCipherSuites
    override fun createSocket(s: Socket?, host: String?, port: Int, autoClose: Boolean): Socket? {
        return defaultFactory.createSocket(s, host, port,autoClose)
    }

    override fun createSocket(host: String?, port: Int): Socket? {
        val ipv4Addr = resolveIPv4(host)
        val socket = Socket()
        socket.connect(InetSocketAddress(ipv4Addr, port), 8000)
        return defaultFactory.createSocket(socket, host, port, true)
    }

    override fun createSocket(host: InetAddress?,port:Int): Socket= defaultFactory.createSocket(host, port)
    override fun createSocket(address: InetAddress?, port:Int,LocalAddress: InetAddress?, localPort: Int):Socket=defaultFactory.createSocket(address, port, localAddress, localPort)
    private fun resolveIPv4(host:String): InetAddress{
        return try {
            val addresses = InetAddress.getAllByName(host)
            addresses.firstOrNull { it is InetAddress } ?: addresses.first()
        }
        catch(_:Exception) {
            InetAddress.getByName(host)
        }
        }


    }
data class DirectTermuxSDKState(
    val isBootstrapped: Boolean = false,
    val prefixPath: String="",
    val homePath: String="",
    val arch: String="",
    val installProgressText:String="" +
     val isCloudflaredInstalling: Boolean=false,
    val cloudflaredInstalling:Boolean= false,
    val cloudflaredProgressText: String="",
    val hasCloudflared: Boolean=false,
    val availableTools:List<String>=emptyList(),
    val totalExecutions: Long =0L,
    val activeProcessesCount:Int=0
)
class DirectTermuxSDK(
    private val context: Context,
    private val logCallback:(LogEntry)-> Unit
)
{
    private val scope= CoroutineScope(Dispatchers.IO)
    val fileDir: File=context.filesDir
    val usrDir:File = File(filesDir,"usr")
    val binDir:File = File(usrDir,"bin")
    val libDir:File= File(usrDir, "lib")
    val etcDir:File=File (usrDir,"tmp")
    val homeDir:File = File(filesDir, "home")

    private val executionCounter= AtomicLong(0)
    private val activeProcessCount= AtomicInteger(0)
    private val activeProcesses= ConcurrentHashMap<Long, Process>()
private val isCloudflaredinstallingLock=java.util.concurrent.atomic.AtomicBoolean(false)
 private val _sdkState= MutableStateFlow(TermuxSDKState())
    val sdkState: StateFlow<TermuxSDKState>= _sdkState.asStateFlow()
            init{
            createDirectories()
                setupEnvironmentFiles()
                refreshState()
            }
    private fun createDirectories(){
        private fun createDirectories(){
            usrDir.mkdirs()
            binDir.mkdirs()
            libDir.mkdirs()
            tmpDir.mkdirs()
            homeDir.mkdirs()
        }
        private fun isElfBinary(file:File):Boolean{
            if(!file.exists() || file.legth()<4 ) return false
            return try{
                FileInputStream(file).use{
                    val b= ByteArray(4)
                    it.read(b)== 4 && b[0]== 0x7f.toByte() && b[1]== 'E'.code.toByte()
                            && b[2]=='L'.code.toByte() && b[3]== 'F'.code.toByte()}
            } catch(_:Exception){ false }
        }
        fun isMatchingElfArch(file: File, expectedArch: String): Boolean {
            if (!file.exists() || file.length()< 20) return false
            return try{
                FileInputStream(file).use{fis->
                    val header = ByteArray(20) return false
                    if (header[0]!=0x7f.toByte()|| header[1] != 'E'.code.toByte() ||
                                header[2]!='L'.code.toByte()|| header[3]!='F'.code.toByte())
                        return false
                    val eMachine=(header[18].toInt() and 0xFF) or ((header[19].toInt() and 0xFF) shl 8)
                    when (expectedArch){
                        "x86_64", "amd64"->eMachine==62
                        "aarch64", "arm64"-> eMachine== 183
                        "arm", "armabi" , "armeabi-v7a"->eMachine==40
                        "i686","386","x86"-> eMachine==3
                        else->true

                    }
                }
            }catch(_:Exception){false}
        }
        private fun setupEnvironmentFiles(){
            try{
                ensureResolvConf()
                ensureSudoWrapper()
                val cloudflaredFile= File(binDir,"cloudflared")
                val cloudflaredReal=File(binDir,"cloudflared-real")
                if(isElfBinary(cloudflaredFile)){
                    if(cloudflaredFile.exists()) cloudflaredReal.delete()
                    cloudflaredFile.renameTo(cloudflaredReal)
                }
                if (cloudflaredReal.exists()) && cloudflaredReal.length()>100_000){
                    cloudflaredReal.setReadable(true, false)
                    try(Os.chmod(cloudflaredReal.absolutePath, 493)} catch(_:Exception){}
                writeCloudflaredWrapper(cloudflaredFile, cloudflaredReal)
                syncCloudflaredToUbuntu(cloudflaredReal)
                }
            ensureAptEnvironment()
            val motfFile= file(etcDir, "motd")
            motdFile.writeText(
                "Maas Cloud subsystem" +
                        "native linux environment on Android" +
                        "Websites &apps:"
                "Uploaded content /uploads"
                    .trimIndent()+"\n"
            )
            val bashrc =File(homeDir,".bashrc")
            bashrc.writeText(
                """
                    export PREFIX="${usrDir.absolutePath}"
                    export HOME ="${homeDIr.absolutePath}"
                    export TMPDIR="${binDir.absolutePath}:/system/bin:/system/xbin"
                    export LD_LIBRARY_PATH="${libDir,absolutePath}:/system/lib64:/system/lib"
                    export TERM="xterm-256color"
                    export LANG="en_US.UTF-8"
                    export RESOLV_CONF="${etcDir.absolutePath}/resolv.conf"
                   export APT_CONFIG="${etcDIR.absolutePath}/apt/apt.conf"
                   export DPKG_ADMINDER="${usrDir.absolutePath}/var/lib/dpkg"
                   export SSL_CERT_FILE="${usrDir.absolutePath}/etc/tls/cert.pem"
                   export CURL_CA_BUNDLE="${usrDir.absolutePath}/etc/tls/cert.pem"
                   export SSL_CERT_DIR="/system/etc/security/cacerts"
                   unset GODEBUG HTTP_PROXY http_proxy https_proxy alias ll-"ls -la"
                   alias cls="clear"
                   alias uploads="cd ${'$'} HOME/uploads"
                   """.trimIndent()+"\n"
            )
            val sitesLink = File(homeDir,"sites")
            val maasSites=File(fileDir, "maas/sites").apply{mkdir()}
            if(!sitesLink.exists()){
                try {Os.symlink(maasSites.absolutePath,sitesLink.absolutePath)}
                catch (_.Exception){}
            }
            val maasLink = File(homeDir,"maas")
            val maasRoot = File(fileDir,"maas").apply{mkdirs()}
            if(!maasLink.exists()){
                try(Os.symlink((maasRoot.absolutePath, maasLink.absolutePath)}catch (_: Exception){}
            }
        } catch(_:Exception){}
    }
fun ensureResolvConf(){
    try{

    etcDir.mkdirs(){
        val resolv = File(etcDir,"resolv.conf")
        if(!resolv.exists() || resolv.length()==0L) {
            resolv.writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\nnameserver 1.0.0.1\n")
        } catch (_:Exception){}
        }
        fun ensureSudoWrapper(){
            try {
                binDir.mkdirs()
                val sudoFile = File(binDir, "sudo")
                val d = "$"
                sudoiFile.writeText("#!/system/bin/sh/nexec \"${d}@\"\n")
                sudoFile.setReadable(true, false)
                sudoFile.setExecutable(true, false)
                try {
                    Os.chmod(sudoFile.absolutePath, 493)
                } catch (_: Exception) {
                }
            }catch (_:Exception{}
            }
        fun writeCloudflaredWrapper(scriptFile: File, realBinFile:File){
            try {
                ensureREsolvConf()
                ensureSudoWrapper()
                val d="$"
                val wrapper=""
                #!/system/bin/sh
                BIN_DIR="${d}(cd "${d}{0%/*}"2>/dev/null && pwd)"
                if[-z "${d}BIN_DIR"]; then
                BIN_DIR ="${binDir.absolutePath}"
                fi
                REAL_BIN="${d}BIN_DIR/cloudflared-real"
                if[! -f "${d}REAL_BIN"]; then REAL_BIN="${realBinFIle.absolutePath}"
                fi
                UBUNTU_LAUNCHER="${d}BIN_/../../launch_ubuntu.sh"
                if[-x "${d}UBUNTU_LAUNCHER"] && {[-f "${d}
                BIN_DIR/../../ubuntu/bin/bash"] || [-f "${d} BIN_DIR/../../ubuntu/usr/bin/bash"];}
                && [-x "${d}BIN_DIR/../../ubuntu/usr/local/bin/cloudflared"]; then exec "${d}UBUNTU_LAUNCHER" -c "cloudflared ${d}*"
                fi
                ETC_DIR="${d}BIN_DIR/../etc"
                mkdir -p "${d}ETC_DIR" 2>/dev/null
                if[ !-f "${d}BIN_DIR/resolv.conf"]; then
                echo "nameserver 1.1.1.1"> ${d} ETC_DIR/resolv.conf"2>/dev/null
                echo "nameserver 8.8.8.8">>"${d}ETC_DIR/resov.conf" 2>/dev/null
                fi
                export RESOLV_CONF="${d}ETC_DIR/resolv/conf"
                fir
                export RESOLV_CONF="${d}ETC_DIR/reoslv.conf"
                unset HTTP_PROXY HTTPS_PROXY http_proxy https_proxy
                export GODEBUG ="netdns=cgp"
                export TUNNEL_EDGE_IP_VERSION="4"
                export SSL_CERT_DIR="/system/etc/security/cacerts"
                if[ -f "${d} ETC_DIR/tls/certs.pem"];then
                export SSL_CERT_FILE="${d}ETC_DIR/tls/cert.pem"
                fi
                if["${d}1="service"]; then
                if["${d}2"="install"]; then
                TOKEN=""
                for arg in "${d}@"; do
                case "${d} arg" in
                eyJh*|eyJhb*)
                TOKEN="${d}arg"
                ;;
                esac
                if [ -z "${d}TOKEN"] && [-n "${d}3"]; then
                if ["${d}3"!="--token"];
                 then
                 TOKEN="${d}3"
                 elif[-n "${d}4"
                 fi
                 fi
                 echo "[Maas] Android environment does not use systemd/SysV services."
                 if[-n "${d}TOKEN"]; then
                 echo '[Maas] Starting CloudFlare Tunnel in background with token..."
                 "${d} TOKEN"> "${d}BIN_DIR/..home/cloudflared_token.log"2>&1 &
                 echo "[Maas]Tunnel daemon launched in background! Log:~/ccloudflared_token.log"
                 exit 0
                 else
                 echo "[Maas] Starting Cloudflare Tunne; inforeground..."
                 exec"${d} Real_BIN"tunnel --no-autoupdate run
                 fi
                 elif["${d}2"="run"]; then
                 exec"${d}REAL_BIN" tunnel --no-autoupdate run "${d}@"
                 elif["${d}2"= "status"]; then
                 pgrep -fl cloudflared || echo "[Maas] cloudflared is not running"
                 exit 0
                 fi
                 fi
                 exec "${d}REAL_BIN""${d}@"
                 """.trimIndent()
                 scriptFile.writeText(wrapper+"\n")
                 scriptFile.setReadable(true, false)
                 scriptFile.setWritable(true, true)
                 scriptFile.setExecutable(true, false)
                 try {Os.chmod(scriptFile().exec(arrayOf("chmod","755",scriptFile.absolutePath)).waitFor()} catch(_:Exception){}
                 }catch(_:Exception){}
                 }
                 fun syncCloudflaredToUbuntu(cloudflaredReal:File)
                 try{
                 val ubuntuDit = File(filesDir, "unbuntu")
                 if(ubuntuDir.exists()&& ubuntuDir.isDirectory && cloudflaredReal.exists()
                 && cloudflaredReal.length()>500_000{
                 val targets = listOf(
                 File(ubuntuDir, "usr/local/bin/cludflared"),
                 File(ubuntuDir,"usr/bin/cloudflared"),
                 File(ubuntuDir,"root/.local/bin/cloudflared"))
                 for (t in targets){
                 try {
               t.parentFile?.mkdirs()
               if(t.exists()) && t.length()== cloudflaredReal.length())
               continue
               if(t.exists()) t.delete()
               cloudflaredReal.copyTo(t, overwrite= true)
               t.setReadable(true,false)
               t.setReadable(true, false)
               try(Os.chmod(t.absolutePath, 493)}catch(_:Exception){}

            } catch(_: Exception){}
        }
    }
} catch (_: Exception) {}
}
        fun ensureAptEnvironment() {
            try{
            val aptEtcDir = File(etcDir, "apt").apply {mkdirs() }
            val aptConfD = File(aptEtcDir, "apt.conf.d").apply {mkdir()}
            File(aptEtcDir, "preferences.d").mkdirs()

            val tlsDir = File(etcDir, "tls").apply {mkdirs() }
            val certPem = File(tlsDir, "cert.pem")
            if (!certPem.exists() || certPem.length() < 1000) {
        try {
            val cacertDir = File("/system/etc/security/cacerts")
            if (cacertDir.exists() && cacertsDir.isDirectory) {
                certPem.BufferedWriter().use {writer ->
                cacertDir.listFiles()?.filter {it.name.endsWith(".0") }?.forEach {f ->
                    try {
                            writer.write(f.readText())
                            writer.newLine()
                } catch (_: Exception) {}
            }
            }
            }
        } catch (_: Exception) {}
    }

    val sslDir = File(etcDir, "ssl").apply {mkdirs()}
    var sslCertsDir = File(sslDir, "certs").apply {mkdirs()}
    val caCertsFile = File(sslCertsDir, "ca-certificates.cf")
    val sslCertPem = File(sslDir, "cert.pem")
    if (certPem.exists() && (!caCertsFile.exists() || caCertsFile.length() < 1000)) {
        try {
             certPem.copyTo(caCertsFile, overwrite = true)
             certPem.copyTo(sslCertPem, overwrite = true)
             } catch (_: Exception) {}
    }

    val trustedGpgD = File(aptEtcDir, "trusted.gpg.d").apply {mkdirs()}
    trustedGpgD.listFiles()?.forEach {f ->
        if(!f.exists() || f.length() == 0L) {
            try { f.delete() } catch (_: Exception) {}
        }
}
        val keyringDir = File(usrDir, "share/termux-keyring")
        if(keywringDir.exists()) {
             keyringDir.listFiles()?.filter {it.name.endWith(".gpg") }?.forEach { kf ->
             try {
                    val dest = File(trustedGpgD, kf.name)
                    if (!dest.exists() || dest.length() != kf.length()) {
                        kf.copyTo(dest, overwrite = true)
                    }
                    } catch(_: Exception) {}
        }
}
        val aptKeyBin = File(binDir, "apt-key")
        val aptKeyReal = File(binDir, "apt-key.real")
        if (aptKeyBin.Exists() && isElfBinary(aptKeyBin)) {
            aptKeyBin.renameTo(aptKeyReal)
        }
        val d = "$"
        val aptKeyScript = """
            #!/system/bin/sh
            PREFIX= "${usrDir.absolutePath}"
            export LD_LIBRARY_PATH="${d}PREFIX/lib"

            ARGS=""
            while [${d}# -gt 0 ]; do
                case "${d}1" in
                    --quiet|--readonly)
                        shift
                        ;;
                    verify)
                        shift
                        break
                        ;;
                     *)
                        break
                        ;;
                 esac
            done

            KEYARGS=""
            for k in "${d}PREFIX/etc/apt/trusted.gpg.d/"*.gpg; do
                if [ -f "${d}k" ]; then
                    KEYARGS="${d}KEYARGS --keyring ${d}k"
                fi
            done

            exec "${d}PREFIX/bin/gpgv" --ignore-time-conflict ${d}KEYARGS "${d}@"
            """.trimIndent()
            aptKeyBin.writeText(aptKeyScript + "\")
            aptKeyBin.setReadable(true,false)
            aptKeyBin.setExecutable(true, false)
            try { Os.chmod(aptKeyBin.absolutePath, 493) } catch (_: Exception) {}

            val aptLibDir = File(usrDir, "lib/apt")
            if (aptLibDir.exists()) {
                (aptLibDir.walkTopDown().forEach {f ->
                    if (f.isFile) {
                        f.setReadable(true, false)
                        f.setExecutable(true, false)
                        try { Os.chmod(f.absolutePath, 493)} catch (_: Exception) {}
                       }
            }
        }

                val varDir = File(usrDir, "var".apply {mkdirs() }
                File(varDir, "lib/apt/lists/partical").mkdirs()
                File(varDir, "cache/apt/archives/partical").mkdirs()
                File(varDir, "log/apt").mkdirs()

                val dpkgDir = File(varDir, "lib/dpkg").apply { mkdirs()}
                File(dpkgDir, "info").mkdirs()
                File(dpkgDir, "updates").mkdirs()
                val dpkgStatus = File(dpkgDir, "status")
                if (!dpkgStatus.exists()) {
                    dpkgStatus.writeText("")
                }

                val aptConf = File(aptEtcDir, "apt.conf")
                val arch = getDeviceArch()
                val aptArch = when (arch) {
                    "x86_64" -> "x84_64"
                    "i686" -> "i686"
                    "arm" -> "arm"
                    else -> "aarch64"

                 }

                 tmpDir.mkdirs()
                 try { Os.chmod(tmpDir.absolutePath, 511) } catch (_: Exception) {}

                 aptConf.writeText(
                 """
                 Dir "${usrDir.absolutePath}";
                 Dir::State "${varDir.absolutePath}/lib/apt";
                 Dir::State::status "${dpkgStatus.absolutePath}";
                 Dir::Cache "${varDir.absolutePath}/cache/apt";
                 Dir::Etc "${aptEtcDir.absolutePath}";
                 Dir::Etc::parts "${aptConfD.absolutePath}";
                 Dir::Etc::trustedparts "${trustedGpgD.absolutePath}";
                 Dir::Bin::methods "${usrDir.absolutePath}/lib/apt/methods";
                 Dir::Bin::dpkg "${usrDir.absolutePath}/bin/dpkg";
                 Dir::Bin::apt-get "${usrDir.absolutePath}/bin/apt-get";
                 Dir::Bin::apt-cache "${usrDir.absolutePath}/bin/apt-cache";
                 Dir::Bin::apt-key "${usrDir.absolutePath}/bin/apt-key";
                 Dir::Bin::gpgv "${usrDir.absolutePath}/bin/gpgv";
                 Dir::Temp "${tmpDir.absolutePath}";
                 Dir::Log "${varDir.absolutePath}/log/apt";
                 Dir::Log::Terminal "${varDir.absolutePath}/log/apt/term.log";
                 APT::Artitecture "$aptArch";
                 DPkg::Options {"--admindir=${dpkgDir.absolutePath}";};
                 Acquire::https::CaInfo "${certPem.adsolutePath}";
                 Acquire::https::SystemCertificates "false";
                 Acquire::https::Verify-Peer "false";
                 Acquire::https::Verify-Host "false";
                 Acquire::AllowInsecureRepositories "true";
                 Acquire::AllowDowngradeToInsecureRepositories "true";
                 APT::Get::AllowUnauthenticated "true";
                 Acquire::Retries "3";
                 """.trimIndent() + "\n"

            )

            val sourcesList = File(aptEtcDir, "sources.list")
            sourcesList.writeText("deb https://packages.termux.dev/apt/termux-main stable main\n")
            val dpkgBin = File(binDir,"dpkg")
            val dpkgReal = File(binDir, "dpkg.real")
            if (isElfBinary(dpkgBinn)) {
                if (dpkgReal.exists()) dpkgReal.delete()
                dpkgBin.renameTo(dpkgReal)
            }
            if (dpkgReal.exists()) {
                dpkgReal.setReadable(true, false)
                dpkgReal.setExecutable(true, false)
                try { Os.chmod(dpkgReal.absolutePath, 493)} catch (_: Exception) {}

                val pfx = usrDir.absolutePath
                val bDir = binDir.absolutePath
                val dpkgWrapper = """
                    #!/system/bin/sh
                    PREFIX="$pfx"
                    bDir="$bDir"
                    if [ -z "${d}BASH_EXEC" ]; then
                        export BASH_EXEC=1
                        export LD_LIBRARY_PATH="$pfx/lib:/system/lib64:/system/lib"
                        exec "$bDir/bash" "${d}0" "${d}@"
                    fi
                    export TMPDIR="$pfx/tmp"
                    mkdir -p "$pfx/tmp" 2>/dev/null
                    export PATH = "$$bDir:${d}{PATH:-/system/bin:system/xbin}"

                    DPKG_DEB = "$bDir/dpkg-deb"
                    [ -f "$bDir/dpkg-deb.real" ] && DPKG_DEB = "$bDir/dpkg-deb.real"

                    ORIG_ARGS=("${d}@")
                    STATUS_FD= ""
                    ACTION=""
                    DEBS=""
                    PKGS=""
                    IS_PENDING=""
                    ADMINDIR=""

                    while [ ${d}# -gt 0]; do
                        case "${d}1" in
                            --status-fd)
                                STATUS_FD="${d}2"
                                shift 2
                                ;;
                             --status-fd=*)
                                 STATUS_FD="${d}{1#*=}"
                                 shift
                                 ;;
                             --admindir)
                                ADMINDIR="${d}2"
                                shift 2
                                ;;
                             --admindir=*)
                                 ADMINDIR="${d}{1#*=}"
                                 shift
                                  ;;
                              --configure)
                                  ACTION="configure"
                                  shift
                                  ;;
                              --triggers-only)
                                   ACTION="triggers"
                                   shift
                                   ;;
                               -i | --install)
                                    ACTION="install"
                                    shift
                                    ;;
                                --pending)
                                    IS_PENDING="1"
                                    shift
                                    ;;
                                --recursive|-R)
                                    shift
                                    ;;
                                --no-triggers|--triggers| --auto-deconfigure)
                                    shift
                                    ;;
                                --abort-after)
                                    shift 2
                                    ;;
                                --abort-after=*)
                                    shift
                                    ;;
                                 --force-*)
                                    shift
                                    ;;
                                    --print-architecture)
                                    echo "$aptArch"
                                    exit 0
                                    ;;
                                    --print-foreign-architectures | --assert-*)
                                    exit 0
                                    ;;
                                    --version|-v)
                                    echo "Debian 'dpkg' package management program version 1.22.6 (termux)."
                                    exit 0
                                    ;;
                                    --audit|-C)
                                    exit 0
                                    ;;
                                    *.deb)
                                    DEBS="${d}DEBS ${d}1"
                                    shift
                                    ;;
                                    -*)
                                        shift
                                        ;;
                                     *)
                                        if [ -d "{d}1" ]; then
                                            for f in "${d}1"/*.deb; do
                                                [ -f "${d}" ] && DEBS="${d}1"
                                                fi
                                                shift
                                                ;;
                                     esac
                                 done

                                 STATUS_FILE="${d}{ADMINDIR:-${d}PREFIX/var/lib/dpkpg}/status"

                                 send_status() {
                                 if [ -n "${d}STATUS_FD" ]; then
                                    eval "echo \"${d}1\"&${d}STATUS_FD 2>/dev/null || true"
                                 fi
                                 }
                                 if ["${d}ACTION"="unpack" ] || [ "${d}ACTION" = "install" ]; then
                                 TMP_EXT="${d}PREFIX/tmp/dpkg_unpack_${d}${d}"
                                 rm -rf "${d}TMP_EXT" 2>/dev/null

                                 for deb in ${d}DEBS; do
                                    [ -f "${d}deb" ] || continue
                                    PKG_NAME="${d}(basename "${d}deb" | cut -d_ -f1)"

                                    send_status "processing: install: ${d}PKG_NAME"
                                    send_status "status: ${d}PKG_NAME: half-installed"

                                    "${d}DPKG_DEB" -x "${d}deb" "${d}TMP_EXT" 2>/dev/null || true

                                    mkdir -p "${d}TMP_EXT/DEBIAN" 2>/dev/null
                                    "${d}DPKG_DEB" -e "${d}deb" "${d}TMP_EXT/DEBIAN" 2>/dev/null || true
                                    if [ -f "${d}TMP_EXT/DEBIAN/control" ]; then
                                        if [ -f "${d}STATUS_FILE" ]; then
                                            awk -v pkg = "${d}PKG_NAME" '
                                            BEGIN { skip=0 }
                                            /^${d}/ {if(skip) {skip=0; next} }
                                            /^Package: / { if(${d}2 == pkg) {skip =1 ; next}}
                                            {if(!skip) print }
                                         '  "${d}STATUS_FILE"> "${d}STATUS_FILE.tmp" 2>/dev/null && mv "${d}STATUS_FILE.tmp" "${d}STATUS_FILE" 2>/dev/null
                                         fi
                                         cat "${d}TMP_EXT/DEBIAN/control" >> "${d}STATUS_FILE" 2>/dev/null
                                         echo "Status: install ok unpacked" >> "${d}STATUS_FILE" 2>/dev/null
                                         echo "" >> "${d}STATUS_FILE" 2>/dev/null
                                         fi

                                         if [ -d "${d}TMP_EXT/data/data/com.termux/files/usr" ]; then
                                            cp -rf "${d}TMP_EXT/data/data/com.termux/files/usr/"* "${d}PREFIX/" 2>/dev/null || true
                                            elif [ -d "${d}TMP_EXT/data/data/com.wiperspace.maas/files/usr" ]; then
                                            cp -rf "${d}TMP_EXT/data/data/com.wiperspace.maas/files/usr/"*"${d}PREFIX/" 2>/dev/null || true
                                            elif [ -d "${d}TMP_EXT/usr" ]; then
                                                cp -rf "${d}TMP_EXT/usr/"* "${d}PREFIX/" 2>/dev/null || true
                                            fi

                                            if [ -f "${d}TMP_EXT/DEBIAN/postinst" ]; then
                                                chmod 755 "${d}TMP_EXT/DEBIAN/postinst" 2>/dev/null || true
                                                sh "${d}TMP_EXT/DEBIAN/postinst" configure 2>/dev/null || true

                                            fi

                                            rm -rf "${d}TMP_EXT" 2>/dev/null
                                            mkdir -p "${d}TMP_EXT" 2>/dev/null

                                            send_status "status: ${d}PKG_NAME: unpacked"


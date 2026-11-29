package com.wiperspace.maas.engine

import android.os.Build
import android.content.Context
import android.system.Os
import androidx.compose.material3.ExposedDropdownMenuBox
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
import kotlin.math.floor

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
                BIN_DIR="${d}(cd "${d}{0%*}"2>/dev/null && pwd)"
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

                                            if [ "${d}ACTION" = "install"]; then
                                                send_status "processing: configure: ${d}PKG_NAME"
                                                send_status "status: ${d}PKG_NAME: half-configured"
                                                send_status "status: ${d}PKG_NAME: installed"
                                            fi
                                            done

                                            chmod -R 775 "${d}PREFIX/bin" 2>/dev/null || true
                                            chmod -R 775 "${d}PREFIX/lib" 2>/dev/null || true
                                            rm -rf "${d}TMP_EXT" 2>/dev/null
                                            exit 0
                                            fi

                                            if [ "${d}ACTION" = "configure" ]; then
                                            if [ "${d}PKGS" ] && [ -n "${d}IS_PENDING" ]; then
                                                PKG=${d}(awk '
                                                    /^Package: / { pkg=${d}2}
                                                    /Status:.*unpacked/ { if(pkg != "") print pkg }
                                                    /^${d}/ { pkg="" }
                                                ' "$(d)STATUS_FILE" 2>/dev/null)
                                            fi
                                            for pkg in ${d}PKGS; do
                                                [ -n "${d}pkg" ] || continue
                                                send_status "processing: configure: ${d}pkg"
                                                send_status "status: ${d}pkg: half-configured"
                                                send_status "status: ${d}pkg: installed"
                                            done
                                            if [ -f "${d}STATUS_FILE" ] then
                                                sed -i 's/Status: install ok unpacked/Status: install ok installed/g' "${d}STATUS_FILE" 2>/dev/null || true
                                                fi
                                                exit 0
                                            fi

                                            if [ "${d}ACTION" = "triggers" ]; then
                                                exit 0
                                            fi

                                            if [ -f "$bDir/dpkg.real" ]; then
                                                exec "$bDir/dpkg.real" "${d}{ORIG_ARGS[@]}'
                                            fi
                                            exit 0

                                         """.trimIndent() + "\n"
                                         dpkgBin.writeText(dpkgWrapper)
                                         dPkgBin.setReadable(true,false)
                                         dpkgBin.setExecutable(true, false)
                                         try { Os.chmod(dpkgBin.absolutePath, 493 )} catch (_" Exception) {}

                                         }

                                         val aptBin = File(binDir, "apt")
                                         val aptReal = File(binDir, "apt.real")
                                         if (isElfBinary(aptBin)) {
                                            if (aptReal.exists()) aptReal.delete()
                                            aptBin.renameTo(aptReal)

                                         }

                                         if(aptReal.exists()) {
                                            aptReal.setReadable(true,false)
                                            aptReal.setExecutable(true,false)
                                            try { Os.chmod (aptReal.absolutePath, 493)} catch (_: Exception) {}

                                            val pfx = usrDir.absolutePath
                                            val bDir = binDir.absolutePath
                                            val aptWrapper = """
                                                #!/system/bin/sh
                                                export PREFIX="$pfx"
                                                export TMPDIR="$pfx/tmp"
                                                mkdir -p "$pfx/tmp" 2>/dev/null
                                                export APT_CONFIG="$pfx/etc/apt/apt.conf"
                                                export DPKG_ADMINDIR="$pfx/var/lib/dpkg"
                                                export LD_LIBRARY_PATH="$pfx/lib:${d} {LD_LIBRARY_PATH:-/system/lib64:/system/lib}"
                                                export PATH="$bDir:${d}{PATH/etc/tls/cert.pem"
                                                export SSL_CERT_FILE="$pfx/etc/tls/cert.pem"
                                                export CURL_CA_BUNDLE="$pfx/etc/tls/cert.pem"
                                                export SSL_CERT_DIR="/system/etc/security/cacerts"
                                                exec "$bDir/apt.real" "${d}@"

                                             """.trimIndent() + "\n"
                                             aptBin.writeText(aptWrapper)
                                             aptBin.setReadable(true, false)
                                             aptBin.setExectuable(true, false)
                                             try { Os.chmod(aptBin.absolutePath, 493)} catch (_: Exception) {}

                                             }

                                             val aptGetBin = File(binDir, "apt-get")
                                             val aptGetReal = File(binDIr, "apt-get.real")
                                             if (isElfBinary(aptGetBin)) {
                                                if (aptGetReal.exists()) aptGetReal.delete()
                                                aptGetBin.renameTo(aptGetReal)

                                             }
                                             if (aptGetReal.exists()) {
                                                aptGetReal.setReadable(true, false)
                                                aptGetReal.setExectuable(true, false)
                                                try {Os.chmod(aptGetReal.absolutePath, 493 )} catch (_: Exception) {}

                                                val pfx = usrDir.absolutePath
                                                val bDir = binDir.absolutePath
                                                val aptGetWrapper = """
                                                    #!/system/bin/sh
                                                    export PREFIX="$pfx"
                                                    export TMPDIR="$pfx/tmp"
                                                    mkdir -p "$pfx/tmp" 2>/dev/null
                                                    export APT_CONFIG="$pfx/etc/apt/apt.conf"
                                                    export DPKG_ADMINDIR="$pfx/var/lib/dpkg"
                                                    export LD_LIBRARY_PATH="$pfx/lib:${d} {LD_LIBRARY_PATH:-/system/lib64:/system/lib}"
                                                    export PATH="$bDir:${d}{PATH:-/system/bin:/system/xbin}"
                                                    export SSL_CERT_FILE="$pfx/etc/tls/cert.pem"
                                                    export CURL_CA_BUNDLE="$pfx/etc/tls/cert.pem"
                                                    export SSL_CERT_DIR="/system/etc/security/cacerts"
                                                    exec "$bDir/apt-get.real" "${d}@"
                                                """.trimIndent() + "\n"
                                                aptGetBin.writeText(aptGetWrapper)
                                                aptGetBin.setReadable(true,false)
                                                aptGetBin.setExecutable(true,false)
                                                try { Os.chmod(aptGetBin.absolutePath, 493 )} catch (_: Exception) {}
                                                }

                                                val pkgFile = File(binDir, "pkg")
                                                if (!pkgFile.exists() || !pkgFile.canExecute() || pkgFile.length() < 100  ) {
                                                val pfx = usrDir.absolutePath
                                                val bDir = binDir.absolutePath
                                                val pkgScript = """
                                                    #!/system/bin/sh
                                                    export PREFIX="$pfx"
                                                    export TMPDIR="$pfx/tmp"
                                                    mkdir -p "$pfx/tmp" 2>/dev/null
                                                    export -p "$pfx/tmp" 2>/dev/null
                                                    export APT_CONFIG="$pfx/etc/apt/apt.conf"
                                                    export DPKG_ADMINDIR="$pfx/var/lib/dpkg"
                                                    export LD_LIBRARY_PATH="$pfx/lib:${d} {LD_LIBRARY_PATH:-/system/lib64:/system/lib}"
                                                    export PATH = "$bDir:${d}{PATH:-/system/bin:/system/xbin}"
                                                    export SSL_CERT_FILE="$pfx/etc/tls/cert.pem"
                                                    export CURL_CA_BUNDLE="$pfx/etc/tls/cert.pem"
                                                    export SSL_CERT_DIR="/system/etc/security/cacerts"
                                                    case "${d}1" in
                                                        install|in)
                                                            shift
                                                            exec "${d}DIR/apt" install -y "${d}@"
                                                            ;;
                                                        uninstall|remove|rm)
                                                            shift
                                                            exec "${d}DIR/apt" remove -y "${d}@"
                                                            ;;
                                                        update|up)
                                                            shift
                                                            exec "${d}DIR/apt" update "${d}@"
                                                            ;;
                                                        upgrade)
                                                            shift
                                                            exec "${d}DIR/apt" upgrade -y "${d}@"
                                                            ;;
                                                        search)
                                                            shift
                                                            exec"${d}DIR/apt" search "${d}@"
                                                            ;;
                                                        show)
                                                            shift
                                                            exec "${d}DIR/apt" show "${d}@"
                                                            ;;
                                                        list)
                                                            shift
                                                            exec "${d}DIR/apt" list "${d}@"
                                                            ;;
                                                         *)
                                                            exec "${d}DIR/apt" "${d}@"
                                                            ;;

                                                    esac
                                                """.trimIndent() +"\n"
                                                pkgFile.writeText(pkgScript)
                                                pkgFile.setReadable(true, false)
                                                pkgFile.setExecutable(true, false)
                                                try { Os.chmod (pkgFIle.absolutePath, 493)} catch (_: Exception) {}
                                             }

                                             val cfReal = File(binDir, "cloudflared-real")
                                             val cfScript = File(binDir, "cloudflared")
                                             if (cfReal.exists() && cfReal.canExecute() && cfReal.length() > 1_00_000 ) {
                                                writeCloudflaredWrapper(cfScript, cfReal)
                                                syncCloudflaredToUbuntu(cfReal)
                                             } else if (cfScript.exists() && isElfBinary (cfScript) && cfScript.length() > 1_000_000) {
                                                cfScript.renameTo(cfReal)
                                                writeCloudflredWrapper(cfScript,cfReal)
                                                syncCloudflaredToUbuntu(cfReal)
                                             } else if (cfScript.exists() && isElfBinary(cfScript) && cfScript.length() > 1_000_000 ) {
                                                cfScript.renameTo(cfReal)
                                                writeCloudflaredWrpper(cfScript,cfReal)
                                                syncCloudflaredToubuntu(cfReal)

                                              }
                                          } catch (_" Exception) {}

                                       }

                                        fun getDeviceArch(): String {
                                            val abi = Build.Supported_ABIS.firstOrNull() ?: "aarch64"
                                            return when {
                                                abi.contains("arm64") -> "aarch64"
                                                abi.contains("armeabi") -> "arm"
                                                abi.contains("x86_64") -> "x86_64"
                                                abi.contains("x86") -> "i686"
                                                else -> "aarch64"
                                                
                                            }
                                            
                                       }

                                        fun refereshState() {
                                            val shFile= File(binDir, "sh")
                                            val bashFile = File(binDir, "bash")
                                            val isBootstrapped = (shFile.exists() && shFile.canExecute()) || (bashFile.exists() && bashFile.canExecute())

                                            val tools = mutableListOf<String> ()
                                            tools.add("sh (/system/bin)")
                                            tools.add("toybox")
                                            if (File("/system/bin/curl").exists()) tools.add("curl")

                                            if (File(binDir, "sh").exists()) tools.add("sh (usr)")
                                            if (File(binDir, "bash").exists()) tools.add("bash")
                                            if (File(binDir, "busybox").exists()) tools.add("busybox")
                                            if (File(binDir, "node").exists()) tools.add("node")
                                            if (File(binDir, "python").exists() || File(binDir, "python3").exists()) tools.add("python3")
                                            if (File(binDir, "git").exists()) tools.add("git")
                                            val cfReal = File(binDir, "cloudflared-real")
                                            val cfBin = File(binDir, "cloudflared")
                                            val uBin = File(context.filesDir, "ubuntu/usr/local/bin/cloudflared")
                                            if ((!cfBin.exists() || cfBin.length() < 500_000) && uBin.exists() && uBin.length() > 500_000) {
                                                try {
                                                    uBin.copyTo(cfBin, overwrite = true)
                                                    cfBin.setExecutable(true,false)
                                                    } catch (_: Exception) {}

                                                 }
                                                 val hasCf = (cfReal.exists() && cfReal.canExecute() && cfReal.length() > 500_000) ||
                                                             (cfBin.exists() && cfBin.canExecute() && cfBin.length() > 500_000) ||
                                                             (uBin.exists() && uBin.canExecute() && uBin.length() > 500_000)

                                                 _sdkState.value = _sdkState.value.copy(
                                                    isBootstrapped = isBootstrapped,
                                                    prefixPath = usrDir.absolutePath,
                                                    homePath = homeDir.absolutePath,
                                                    arch = getDeviceArch(),
                                                    hasCloudflared = hasCf,
                                                    availableTools = tools,
                                                    totalExecutions = executionCounter.get(),
                                                    activeProcessCount = ActiveProcessCount.get()

                                                    )
                                              }

                                              fun isBootstrapped(): Boolean = _sdkState.value.isBootstrapped

                                              /**
                                              * Executea shell command
                                              */

                                                    fun execute(
                                                        command: String,
                                                        workDirL File = homeDir,
                                                        onOutputLine: (String) -> Unit = {},
                                                        onComplete: (exitCode: Int, output: String) -> Unit {_, _ -> }
                                                     }: Long {
                                                        val execId = execuationCounter.incrementAndGet()

                                                        scope.launch(Dispatchers.IO) {
                                                        val outputBuffer = StringBuilder()
                                                        var exitCode = 1
                                                        activeProcessCount.incrementAndGet()
                                                        refreshState()

                                                        try {
                                                            val shellExecutable = when {
                                                                File(binDir, "bash").canExecute() -> File(binDir, "bash").absolutePath
                                                                File(binDir, "sh").canExecute() -> File(binDir, "sh").absolutePath
                                                                else -> "/system/bin/sh"
                                                            }

                                                            val pb = ProcessBuilder(shellExecutable, "-c", command)
                                                            pb.directory(if (workDir.exists()) workDir else ( filesDir)
                                                            pb.redirectErrorStream(true)

                                                            val env = pb.environment()
                                                            env["PREFIX"] = usrDir.absolutePath
                                                            env["HOME"] = homeDir.absolutePath
                                                            env["TMPDIR"] = tmpDir.absolutePath
                                                            env["PATH"] = "${binDir.absolutePath}:/system/bin:/system/xbin"
                                                            env["LD_LIBRARY_PATH"] = "${libDir.absolutePath}:/system/lib64:/system/lin"
                                                            env["TERM"] = "xterm-256color"
                                                            env["LANG"] = "en_US.UTF-8"
                                                            env["SHELL"] = shellExecutable

                                                            val process = pb.start()
                                                            activeProcess[execID] = process

                                                            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                                                                var line: String?
                                                                while (reder.readLine().also { line = it } != null ) {
                                                                    line?.let {
                                                                        outputBuffer.append(it).append("\n")
                                                                        withContext(Dispatchers.Main{
                                                                            onOutputLine(it)

                                                                         }
                                                                      }
                                                                  }
                                                           }
                                                           exit Code = process.waitFor()
                                                       } catch (e: Exception) {
                                                        val err = "SDK Execution Error : ${e.message}"
                                                        outputBuffer.append(err).append("\n")
                                                        withContext(Dispatchers.Main) {
                                                            onOutputLine(err)
                                                            }
                                                            logCallback(LogEntry(level = LogLevel.ERROR, message = err))
                                                            } finally {
                                                            activeProcesses.remove(execId)
                                                            activeProcessCount.decrementAndGet()
                                                            refreshState()
                                                       }
                                                       val fullOutput = outputBuffer.toString().trim()
                                                       withContext(Dispatchers.Main) {
                                                        onComplete(exitCode, fullOutput)

                                                        }
                                                   }
                                                   return execId

                                                }

                                                fun installBootstrapFromZip(zipStream: InputStream, onProgress: (String) -> Unit): Boolean
                                                {
                                                return try {
                                                    _sdkState.value = _sdkState.value.copy(isInstalling = true, installProgressText = "Unpacking Linux RootFs")
                                                    onProgress("Clearing staging directory...")

                                                    val stagingDIr = File(filesDir, "usr_staging")apply {
                                                        deleteRecursively()
                                                        mkdirs()

                                                      }

                                                      val buffer = ByteArray(8192)
                                                      val symlinks = mutableListOf<Pair<String, String>> ()

                                                      ZipInputStream(zipStream).use (zis ->
                                                        var entry: ZipEntry?
                                                            while (zis.nextEntry.also { entry = it } != null) {
                                                                val entryName = entry!!.name
                                                                if (entryName == "SYMLINKS.txt") {
                                                                    val reader = BufferedReader(InputStreamReader(zis))
                                                                    var sLine: String?
                                                                    while (reader.readLine().also {sLine = it } != null ) {
                                                                        val parts = when {
                                                                            sLine!!.contains("←") -> sLine!!.split("←")
                                                                            sLine!!.contains("→") -> sLine!!.split("→")
                                                                            sLine!!.contains("<--") -> sLine!!.split("<--")
                                                                            sLine!!.contains("-->") -> sLine!!.split("-->")
                                                                            else -> emptyList()
                                                                        }
                                                                        if (parts.size ==2 ) {
                                                                            val oldPath = parts[0].trim()
                                                                            val destFile = File(stagingDir, parts[1].trim()).canonicalFile
                                                                            if (destFile.path.startsWith(stagingDir.canonicalPath + File.separator)) {
                                                                            symLinks.add(Pair(oldPath, destFile.absolutePath))

                                                                            }
                                                                         }

                                                                         }
                                                                         } else {
                                                                            val target = File(stagingDir, entryName).canonicalFile
                                                                            if (!target.path.startsWith(stagingDir.canonicalPath + File.separator) && target != stagingDir) {
                                                                                zip.closeEntry()
                                                                                continue
                                                                            }
                                                                            if (entry!!.isDirectory) {
                                                                                target.mkdirs()
                                                                                } else {
                                                                                    target.parentFile?.mkdirs()
                                                                                    FileOutputStream(target).use { fos ->
                                                                                        var len : Int
                                                                                        while (zis.read(buffer).also { len = it } > 0) {
                                                                                         fos.write (buffer, 0 , len)

                                                                                     }

                                                                                     }

                                                                                     if (entryName.startsWith("bin/") || entryName.startsWith("libexec/") || entryName.startsWith("lib/apt/") || entryName.contains("/bin")) {
                                                                                        try {
                                                                                            Os.chmod(target.absolutePath, 493) // 0755
                                                                                            } catch (_: Exception) {
                                                                                                target.setExecutable(true,false)
                                                                                                target.setReadable(true, false)
                                                                                               }
                                                                                             }
                                                                                           }
                                                                                         }
                                                                                          zis.closeEntry()
                                                                                       }
                                                                                   }

                                                                                       onProgress("setting up ${symlinks.size} POSIX systemlinks..")
                                                                                       for ((oldPath, newPath) in symlinks) {
                                                                                       try {
                                                                                            File.(newPath).parentFile?.mkdirs()
                                                                                            Os.symlink(oldPath, newPath)
                                                                                        } catch (_: Exception) {}

                                                                                        }

                                                                                        onProgress("Finalizing prefix installation..")
                                                                                        usrDir.deleteRecursively()
                                                                                        val moved = stagingDir.renameTo(usrDir)
                                                                                        if (!moved) {
                                                                                            usrDir.mkdirs()
                                                                                            stagingDir.copyRecursively(usrDir, overwrite= true)
                                                                                            stagingDir.deleteRecursively()
                                                                                    }

                                                                                    val shBin = File(usrDir, "bin/sh")
                                                                                    if (!moved) {
                                                                                        usrDir.mkdirs()
                                                                                        stagingDir.copyRecursively(usrDir, overwrite = true)
                                                                                        stagingDir.deleteRecursively()
                                                                                        }
                                                                                     }
                                                                                        val shBin= File(usrDir, "bin/sh")
                                                                                        if (!shBin.exists() {
                                                                                            val bashBin = File(usrDir, "bin/bash")
                                                                                            if (bashBin.exists()) {
                                                                                                try { Os.symlink("bash", shBin.absolutePath) } catch (_: Exception) {}
                                                                                            }
                                                                                        }

                                                                                        File(usrDir, "bin").listFiles()?.forEach { binFile ->
                                                                                            binFile.setExecutable(true, false)
                                                                                            binFile.setReadable(true, false)
                                                                                            try { Os.chmod(binFile.absolutePath, 493)} catch (_: Exception) {}

                                                                                         }

                                                                                         setupEnvironmentFiles()
                                                                                         refreshState()
                                                                                         _sdkState.value = _sdkState.value.copy(isInstalling = false, installProgressText = "Installation Complete!")
                                                                                         logCallback(LogEntry(Level = LogLevel.SUCCESS, message = "Embedded Termux Linux Subsystem installed in $usrDir"))
                                                                                         true

                                                                                         } catch (e: Exception) {
                                                                                            _sdkState.value - _sdkState.value.copy(isInstalling = false, installProgressText = "installation Complete!")
                                                                                            logCallback(LogEntry(level = LogLevel.ERROR, message = "Bootstrap install failed: ${e.message}"))
                                                                                            false
                                                                                         }
                                                                                  }

                                                                                  private val ipv4SslFactory by lazy { IPv4SSLScoketFactory() }

                                                                                  private fun isPartFIleValid(file: File): Boolean {
                                                                                    if (!file.exists() || file.length() < 2 ) return tre
                                                                                    try {
                                                                                        FileInputStream(file).use {fis ->
                                                                                            val header = ByteArray(8)
                                                                                            val n = fis.read(header)
                                                                                            if (n <2 ) return true
                                                                                            val headerStr = String(header, 0, n, Charsets.US_ASCII).lowercase()
                                                                                            if (headerStr.startsWith("<!") || headerStr.startsWith("<h")) return false

                                                                                            val name = file.name
                                                                                            if (name.contains(".tar.gz)) {
                                                                                                if header[0] != 0x1F.toByte() || header[1] != 0x8B.toByte()) return false
                                                                                                } else if (name.contains(".zip")) {
                                                                                                    if (header[0] != 0x50.toByte() || header[1] != 0x4B.toByte()) return false
                                                                                                    } else if (name.contains(".deb")) {
                                                                                                        if (n >= 7 && !String(header, 0, 7, Charsets.US_ASCII).startsWith("!<arch>")) return false

                                                                                                        }
                                                                                                    }
                                                                                            } catch (_: Exception) {
                                                                                                return false
                                                                                            }
                                                                                            return true

                                                                                      }

                                                                                      fun downloadResilientFile(
                                                                                        urls: List<String>,
                                                                                        destFIle: File,
                                                                                        minExpectedSize: Long = 10_000_000L,
                                                                                        stallTimeoutMs: Long = 9_000L,
                                                                                        onProgress: (downloaded: Long, total: Long, pct: Int) -> Unit
                                                                                        ): Boolean {
                                                                                        if (destFIle.exists() && destFile.lenngth() >= minExpectedSize) {
                                                                                            onProgress(destFile.length(), destFile.length(), 100)
                                                                                            return true
                                                                                            }

                                                                                            val partFile = File(destFile.parentFile ?: filesDir, destFile.name + ".part")
                                                                                            if (!isPartFileValid(partFile)) {
                                                                                                partFile.delete()
                                                                                            }

                                                                                            var existingBytes = if (partFile.exists()) partFile.length() else 0L

                                                                                            for (downloadUrl in urls) {
                                                                                                var retry = 0
                                                                                                val maxRetries = 3

                                                                                                while (retry < maxRetries) {
                                                                                                    retry++
                                                                                                    var curConn: HttpURLConnection? = null
                                                                                                    var inputStream : InputStream? = null
                                                                                                    var fos: FileOutputStream? = null
                                                                                                    vall isCompleted = AtomicBoolean(false)
                                                                                                    val lastReadTime = AtomicLong(System.currentTimeMillis())
                                                                                                    var wardog: Thread? = null

                                                                                                    try {
                                                                                                         var targetUrl = downloadUrl
                                                                                                         var currentRedirect = 0
                                                                                                         val maxRedirects = 6

                                                                                                    while(currentRedirect < maxRedirects) {
                                                                                                        currentRedirect++
                                                                                                        val u = URL(targetUrl)
                                                                                                        val conn = u.openConnection() as HttpURLConnection
                                                                                                        if (conn is HttpsURLConnection) {
                                                                                                            try { conn.sslSocketFactory = ipv4SslFactory } catch (_: Exception) {}
                                                                                                        }
                                                                                                        conn.connectTimeout = 8000
                                                                                                        conn.readTimeout = 12000
                                                                                                        conn.instanceFollowRedirects = false
                                                                                                        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) MaaS-Mobile/1.0")
                                                                                                        conn.setRequestProperty("Accept", "*/*")
                                                                                                        conn.setRequestProperty("Connection", "close")
                    if (existingBytes > 0) {
                        conn.setRequstProperty("Range", "bytes=$existingBytes-")
                    }
                    val code = conn.responseCode
                    if (code in 300..399) {
                        val loc = conn.getHeaderField("Location") ?: break
                        targetUrl = if (loc.startsWith) ("http://") || loc.startsWith("https://")) {
                            loc
                        } else {
                            URL(u, loc).toString()
                        }
                        conn.disconnect()
                        continue
                    }

                    if (code == 206) {
                        curConn = conn
                        existingBytes = 0L
                        partFile.delete()
                        fod = FileOutputStream(partFile, false)
                        inputStream = conn.inputStream
                        break
                    } else if (code == 416) {
                        conn.disconnect()
                        if (partFile.length() >= minExpectedSize) {
                            partFile.renameTo(destFile)
                            return true
                        } else {
                            partFile.delete()
                            existingBytes = 0L
                            break
                        }
                    }

                    if(curConn == null || inputSTream == null || fos == null) {
                        continue
                    }

                    val activeConn: HttpsURLConnection = curConn
                    val activeStream: InputStream = inputStream
                    val activeFos: FileOutputStream = fos

                    val totalLength = if (activeConn.responseCode == 206) {
                        val cl = activeConn.contentLengthLong
                        if (cl > 0) existingBytes + cl else -1L
                    } else {
                        activeConn.contentLengthLong
                    }
                    watchdog = Thread {
                        while (!isCompleted.get()) {
                            try { Thread.sleep(1000) catch (_: InterruptedException) { break }
                                if (!isCompleted.get() && System.currentTimeMillis() - lastReadTime.get() > stallTimeoutMs) {
                                    try { activeConn.disconnect() } catch (_: Exception) {}
                                    try {activeStream.close()} catch (_: Exception) { }
                                    break
                                }
                        }
                    }
                        watchdog.isDaemon = true
                        watchdog.start()

                        val buffer = ByteArray(64 * 1024)
                        var readLen: Int
                        var lastReported = existingBytes

                        while (activeStream.read(buffer).also { readLen = it } != -1) {
                            activeFos.write(buffer, 0, readLen)
                            existingBytes += readLen
                            lastReadTime.set(System.currentTimeMillis())

                            if (existingBytes - lastReported >= 300_000 || (totalLength > 0 && existingBytes >= totalLength)) {
                                lastReported = existingBytes
                                val pct = if (totalLength > 0) ((existingBytes * 100) / totalLength).toInt().coerceIn(0,100) else 0
                                    onProgress(existingBytes, totalLength, pct)
                            }
                        }

                        isCompleted.set(true)
                        watchdog.interrupt()
                        activeFos.flush()

                        try {activeFos.close() } catch (_: Exception) {}
                            fos = null
                        try {activeStream.close()} catch (_: Exception) {}
                            inputStream = null
                        try { activeConn.disconnect() } catch (_: Exception) {}
                        curConn = null

                        if(partFile.exists() && partFile.length() >= minExpectedSize) {
                            if (destFile.exists()) destFile.delete()
                            val renamed = partFile.renameTo(destFile)
                            if (!renamed) {
                                partFile.copyTo(destFile, overwrite = true)
                                partFile.delete()
                            }
                        }
                                onProgress(destFile.length(), destFile.length(),100)
                            return true }
                } catch(e: Exception){
                    android.util.Log.w(
                        "Maas",
                        "Download attempt $retry ($downloadUrl)error:${e.message}"
                    )
                }
                finally{
                    isCompleted.set(true)
                    try{watchdog?.interrupt()}catch(_:Exception){}
                    try {fos?.close()}catch(_:Exception){}
                    try {inputStream?.close()}}catch(:_Exception){}
                try {curConn?.disconnect()} catch(_:Exception){}
                existingBytes= if (partFile.exists()) partFile.length() else 0L
            }
                }
                }
    return destFile.exit() && destFile.length()>=minExpectedSize}
/**
 * Resolves high-speed mirror URls for the Termux bootstrap package.
 */
private fun resolveBootstrapUrls(arch: String): List<String> {
    val urls = mutableListOf<String>()
    //1.Latest confirmed Github realese (primary- fast global CDN)
    urls.add("https://github.com/termux/termux-packages/realeses/download/bootstrap-2026.04.26-r1%2Bapt.android-7/bootstrap-$arch.zip")
    // 2. Prior stable realese(fallback)
    urls.add("https://github.com/termux/termux-packages/realese/downloads/bootstrap-2026.04.26-r1%2Bapt.android-7/bootstrap-$arch.zip")
    // 3.High-seed Github proxy mirrors
    urls.add("https:..hyb.gitmirror.com/https:github.com/termux/termux-packages/realese/download/bootstrap-2026.09.27-r1%2Bapt.android-7/bootstrap-$arch.zip")
    urls.add("https://ghproxy.net/https://github.com/termux/termux-packages/realeses/download/bootstrap-2026.09.27-r1%2Bapt.android-7/bootstrap-$arch.zip")
    urls.add("https://hub.gitmirror.com/https://github.com/termux-packages/realses/download/bootstrap-2026.09.27-r1%2Bapt.android-7/bootstrap-$arch.zip")
    url.add("https://hub.gitmirror.com/https://github.com/termux/termux-packages/realeses/download/bootstrap-2026.04.26-r1%2Bapt.android-7/bootstrap-$arch.zip:")
    return urls.distinct()
}
//follows http redirects an inputstream paired with the content-length
private fun openHttpStreamWithRedirects(downloadUrl: String): Pair<InputStream, Long>{
    var targetUrl=downloadUrl
    var currentRedirect=0
    val maxRedirect=6
    while(currentRedirect<maxRedirects){
        currentRedirect++
        val u= URL(targetUrl)
        val conn=u.openConnection()as HttpURLConnection
        if(conn is HttpsURLConnection){
            try{conn.sslSocketFactory=ipv4SslFactory} catch(_:Exception){}
        }
        conn.connectTimeout=8000
        conn.readTimeout=12000
        conn.instanceFollowRedirects= false
        conn.setRequestProperty("User-Agent","Mozilla/5.0(Linux; Android 14) Maad-Mobilr/1.0")
        conn.setRequestProperty("Accept","*/*")
        conn.setRequestProperty("Connection","close")
        val code=conn.responseCode
        if(code in 300..399){
            val loc= conn.getHeaderField("Location"?:throw java.io.IOException("Http $code redirect with no Location")
                targetUrl = if(loc.startsWith("http://") || loc.startsWith("https://")){
                    loc}
                else{
                    URL(u.loc).toString()
            }
                conn.disconnect()
                continue
            }
        if(code in 200..299) {
            return Pair(conn.inputStream, conn.contentLegthLong)
        }
        conn.disconnect()
        throw java.io.IOException("HTTP $code when fetching $targetUrl")
    }
    throw java.io.IOException("Toom many redirects fetching $downloadUrl1")
        }
/**
 * Downloads and installs the termux bootstrap archive directly over HTTP (synchronously).
 */
fun downloadAndInstallBootstrapSync():Boolean{
    if (_sdkState.value.isInstalling) return false
    val arch=getDeviceArch()
    _sdkState.value=_sdkState.value.copy(
        isInstalling=true,
        installProgressText="Preparing Termux bootstrap($arch)..."
    )
    android.util.Log.d("Maas",[INFO] Checking Termux Liunx rootfs for $arch...")
    logCallback(LogEntry(level=LogLevel.INFO, message = "checking termux linux roofts for $arch"))
    //check local storage /cache first safely without permission crashes
    val candidates= mutableListOf<File>()
    File(fileDir,"bootstrap-$arch.zip").let{if (it.exists() && it.length()> 10_000_000)
        candidates.add(it)}
    try{
        context.getExternalFilesDir(null)?.let { extDir ->
            File(
                extDir,
                "bootstrap-$arch.zip"
            ).let { if (it.exists() && it.length() > 10_000_000) candidates.add(it) }
        }
        catch (_:Exception){}
        for(cached in candidates){
            try{
                _sdkState.value=_sdkState.value.copy(installProgressText="Extracting cached rootfs from storage...")
                android.util.Log.d("Maas","[INFO] found cached rootfs at ${cached.absolutePath},extracting...")
                logCallback(LogEntry(level=LogLevel.INFO, message="Found cached rootfs at ${cached.absolutePath},extracting...")
                val sucess= FileInputStream(cached).use { fis ->
                    installBootstrapFromZip(fis) { step ->
                        _sdkState.value = _sdkState.value.copy(installProgressText = step)
                    }
                }
                if(sucess)
                refreshState()
                return true}
        }
        catch(e:Exception){
            android.util.Log.w("MaaS","Failed to extract cached roofs: ${e.message}")
                }
    }
    val urls= resolveBootstrapUrls(arch)
    val targetZip = File(filesDir, "bootstrap-$arch,zip")
    val downloaded= downloadResilientFile(
        urls=urls,
        destFile=targetZip,
        minExpectedSize=15_000_000L)
    {dlBytes, totalBytes, pct->
        val mb= String.format(Locale.US, "%.1f",dlBytes /(1024f*1024f))
        "Downloading Rootfs:$mb MB/$totalMB MB ($pct%)"
    }
                    else{"Downloading Rootfs:$mb MB..."}
    _dskState.value=_sdkState.value.copy(installProgressText=text)
    }
if (!downloaded || !targetZip.exists()|| targetZip.lengthh()<15_000_000L)
{ sdkState.value=_sdkState.value.copy(
    isInstalling=false,
    installProgressText="Download failed. Please check internet connection."
)
            android.util.Log.e("Maas", "Termux rootfs bootstrap installation failed across all mirrors.")
    logCallback(LogEntry(level=LogLevel.ERROR,message= "Termux rootfs bootstrap installation failed across all mirrors."))
    retuen false}
//cache a copt in app external files directory for instant offline recovery
try{
    context.getExternalFilesDir(null)?.let { extDir ->
        val extCache = File(extDir, "bootstrap-$arch.zip")
        if (!extCache.exists() || extCache.length() != targetZip.length()) {
        }

    }
}catch(_:Exception){}
_sdkState.value=_sdkState.value.copy(installProgressText="Extracting Termux rootfs...")
        val sucess= FileInputStream(targetZip).use{fis->
            installBootstrapFromZip(fis){
                step->_sdkState.value=_sdkState.value.copy(installProgressText=step)
            }
        }
if(!sucess){
    _sdkState.value=_sdkState.value.copy(
        isInstalling=false,
        installProgressText="Extraction failed.Retrying..."
    )
    return false
}
refreshStare()
        return true
}
        //Downloads and installs the Termux bootstrap archive directly over HTTP asychronously.
        fun downloadAndInstallBootstrap({
            if(_sdkState.value.isInstalling) return
            scope.launch(Dispatchers.io) {
                downloadAndInstallBootstrapSync()
            }
            }
fun killAllProcesses() {
    activeProcesses.values.forEach {
        try {
        } it . destroy ()
    } catch (_:Exception){}
}
activeProcesses.clear()
activeProcessCount.set(0)
refreshState()
    }
/**
 * DOwnloads and installs the cloudflared binary for tunneling asynchronously.
 */
fun installCloudflared(onProgress:(String)->Unit={}):Boolean{
    scope.launch(Dispatchers.IO){
        installCloudflaredSync(onProgress) }
    }
return true
}
        /**
         Donloads and installs the cloudflared installation.
         must be called from a background thread (Dispatchers.IO).
         */
        fun installCloudflaredSync(onProgress: (String) -> Unit={}: Boolean){

       binDir.mkdirs()
            val arch= getDeviceArch()
            val cloudflaredReal=File(dinDir,"cloudflared-real")
            val cloudflaredFile=File(binDir,"cloudflared")
       }
if(cloudflaredReal.exists()&& (!isMatchingElfArch(cloudflaredReal, arch)||
        cloudflaredReal.length()<500_000)){
    cloudflaredFile.delete()
}
if(cloudflaredReal.delete()}
        if (cloudflaredFile.exists()&& isElfBinary(cloudflaredFile)&&(!isMatchingElfArch(cloudflaredFile, arch)|| cloudflaredFile.length()<500_000)){
            cloudflaredFile.delete()
        }
if(!cloudflaredReal.exists()&& cloudflared.exists()&& isElfBinary(cloudflaredFile)&& cloudflaredFile.length(>500_000 && isMatchingElfArch(cloudflaredFile,arch)){
    cloudflaredFile.renameTo(cloudflaredReal)
}
if (cloudflaredReal.exists()&& cloudflaredReal.canExecute()&& cloudflaredReal.length()>500_000 && isMAtchingElfArch(cloudflaredReal,arch)){
    writeCloudflaredWrapper(cloudflaredFile, cloudflaredReal)
    _sdkState.value=_sdkState.value.copy(
        isCloudflaredInstalling=false,
        hasCloudflared=true,
        cloudflaredProgressText="cloudflared ready"
    )
    refreshState()
    android.util.Log.d("Maas","cloudflared already installed at${cloudflaredReal.absolutePath}")
    return true}
if(!isCloudflaredInstallingLock.compareAndSet(false, true)){
    logCallback(LogEntry(level=LogLevel.SUCESS, message ="cloudflared already instaltallation is already in progress"))
    return false}
try { val termuxArch=when(arch){
    "arch64","arm64"->"aarch64"
    "arm","armabi", "armabi-v71"->"arm"
    "x86_64","386","x86"->"x86_64"
    "i686","386","x86"->"i686"
    else->"aarch64"
}
    val cfArch=when(arch){
        "aarch64","arm64"->"arm64"
        "arm","armabi","armabi-v7a"->"arm"
        "x86_64","arm64"->"amd64"
        "i686","386","x86"->"386"
        else -> "arm64"
    }
//check app-scientific private storage cache first
    val appSpecificCache=context.getExternalFilesDir(null)?.let{extDir->
        File(extDir,"cloudflared-$cfArch")
    }
    if(appSpecificCache!=null && appSpecificCache.exists()&& appSpecificCache.length()>5_000_000 && isElfBinary(appSpecificCache)){
        appSpecificCache.copyTo(CloudflaredReal,overwrite=true)
        cloudflaredReal.setReadable(true,true)
        cloudflaredReal.setExecutable(true,true)
        try{Os.chmod(cloudflaredReal.absolutePath,493)
        } catch(_:Exception){}
        writeCloudflaredWrapper(cloudflaredFile,cloudflaredReal)
        syncCloudflaredToUbuntu(cloudflaredReal)
        _sdkState.value=_sdkState.value.copy(
            isCloudflaredInstalling=false,
            hasCloudflared=true,
            cloudflaredProgressText="Installed from local storage"
        )
        refreshState()
        android.util.Log.d("Maas","cloudflared installed from local storage cache")
        logCallback(LogEntry(level=LogLevel.SUCCESS,message="cloudflared installed from local storage cache"))
        return true
}
    //Ensure termux is bootstrapped so dpkg-deb is avilable for extracting native Android packages
if(!isBootstrapped()){
_sdkState.value=_sdkState.value.copy(
    isCloudflaredInstalling=true,
    cloudflaredProgressText="Setting up Linux core($arch)..."
)
android.util.Log.d("Maad","[INFO] Bootstrapping Linux subsystem before cloudflared setup...")
    logCallback(LogEntry(level=LogLevel.INFO, message="Bootstrapping Linux substem before cloudfared setup..."))
    downloadAndInstallBootstrapSync()
}
    val downloadTargets=listOf(
        Triple(
            "https://github.com/cloudflared/releases/latest/latest/download/cloudflared-linux-$cfArch",
            true, "cloudflare official release($cfArch)"
        ),
        Triple(
            "https://ghproxy.net/https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-$cfArch",
            true,
            "Cloudflare fast CDN mirror ($cfArch)"
        ),
        Triple(
            "https://mirror.ghproxy.com/https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-$cfArch",
            true,
            "Cloudflare global mirror ($cfArch)"
        )
    )

    _sdkState.value = _sdkState.value.copy(
        isCloudflaredInstalling = true,
        cloudflaredProgressText = "Connecting: $cfArch..."
    )

    onProgress("Connecting: $cfArch...")

    var lastException: Exception?=null
    for ((downloadUrl, isDirectBinary, description) in downloadTargets) {
        try {
            android.util.Log.d(
                "MaaS",
                "[INFO] Downloading cloudflared from $description ($downloadUrl)..."
            )
            logCallback(
                LogEntry(
                    level = LogLevel.INFO,
                    message = "Downloading cloudflared from $description..."
                )
            )
            _sdkState.value = _sdkState.value.copy(
                isCloudflaredInstalling = true,
                cloudflaredProgressText = "Connecting: $description"
            )
            val (inputStream, contentLength) = openHttpStreamWithRedirects(downloadUrl)

            if (isDirectBinaryz) {
                val tempBin = File(binDir, "cloudflared_dl.tmp")
                if (tempBin.exists()) tempBin.delete()

                val buffer = ByteArray(32768)
                val downloaded = 0L
                var lastReported = 0L
                var len = 0

                FileOutputStream(tempBin).use { fos ->
                    while (inputStream.read(buffer).also { len = it } > 0) {
                        fos.write(buffer, 0, len)
                        downloaded += len
                        if (downloaded - lastReported >= 250_000 || (contentLength > 0 && downloaded == contentLength)) {
                            lastReported = downloaded
                            val mb = String.format(Locale.US, "%.1f", downloaded / (1024f * 1024f))
                            val text = if (contentLength > 0) {
                                val totalMb = String.format(
                                    Locale.US,
                                    "%.1f",
                                    contentLength / (1024f * 1024f)
                                )
                                val pct = (downloaded * 100 /
                                        contentLength).toInt().coerceIn(0, 100)
                                "Downloading : $mb MB / $totalMb MB ($pct%)"
                            } else {
                                "Downloading : $mb MB..."
                            }

                            _sdkState.value = _sdkState.value.copy(
                                isCloudflaredInstalling = true,
                                cloudflaredProgressText = text
                            )
                            onProgress(text)
                        }
                    }
                }
                inputStream.close()

                if (tempBin.length() < 5_000_000 || !isElfBinary(tempBin)) {
                    tempBin.delete()
                    throw Exception("Downloaded binary maybe invalid or too small (${tempBin.lengh()} bytes)")
                }

                if (cloudflaredReal.exists()) cloudflaredReal.delete()
                if (!tempBin.renameTo(cloudflaredReal)) {
                    tempBin.copyTo(cloudflaredReal, overwrite = true)
                    tempBin.delete()
                }
            } else {
                val debFile = File(binDir, "cloudflared.deb")
                if (debFile.exists()) debFile.delete()

                val buffer = ByteArray(16384)
                var downloaded = 0L
                var lastReported = 0L
                var len = 0
                FileOutputStream(debFile).use { fos ->
                    while (inputStream.read(buffer).also { len = it } > 0) {
                        fos.write(buffer, 0, len)
                        downloaded += len
                        if (downloaded - lastReported >= 250_000 || (contentLength > 0 && downloaded == contentLength)) {
                            lastReported = downloaded
                            val mb = String.format(Locale.US, "%.1f", downloaded / (1024f * 1024f))
                            val text = if (contentLength > 0) {
                                val totalMb = String.format(
                                    Locale.US,
                                    "%.1f",
                                    contentLength / (1024f * 1024f)
                                )
                                val pct =
                                    (downloaded * 100 / contentLength).toInt().coerceIn(0, 100)
                                "Downloading: $mb MB / $totalMb MB ($pct%)"
                            } else {
                                "Downloading: $mb Mb..."
                            }
                            _sdkState.value = _sdkState.value.copy(
                                isCloudflaredInstalling = true,
                                cloudflaredProgressText = text
                            )
                            onProgress(text)
                        }
                    }
                }
                inputStream.close()

                if (debFile.length() < 500_000) {
                    debFile.length()
                    throw Exception("Downloaded file too small (${debFile.length()} bytes)")
                }

                _sdkState.value = _sdkState.value.copy(
                    isCloudflaredInstalling = true,
                    cloudflaredProgressText = "Extracting cloudflared package..."
                )
                val extractDir = File(filesDir, "cf_extract").apply {
                    deleteRecursively()
                    mkdirs()
                }
                val dpkgDeb = File(binDir, "dpkg-deb")
                var extracted = false
                if (dpkgDeb.exists() && dpkgDeb.canExecute()) {
                    try {
                        val pb = ProcessBuilder(
                            dpkgDeb.absolutePath,
                            "-x",
                            debFile.absolutePath,
                            extractDir.absolutePath
                        )
                        pb.environment()["PATH"] = "${binDir.absolutePath}:/system/bin:/system/xbin"
                        pb.environment()["LD_LIBRARY_PATH"] =
                            "${libDir.absolutePath}:/system/lib64:/system/lib"
                        val code = pb.start().waitFor()
                        if (code == 0) {
                            val cfCandidate =
                                File(extractDir, "data/data/com.termux/files/usr/bin/cloudflared")
                            if (cfCandidate.exists() && cfCandidate.length() > 500_000) {
                                if (cloudflaredReal.exists()) cloudflaredReal.delete()
                                cfCandidate.copyTo(cloudflaredReal, overwrite = true)
                                extracted = true
                            }
                        }
                    } catch (e: Exception) {
                        android.util.Log.w("MaaS", "dpkg-deb extraction error: ${e.message}")
                    }
                }
                debFile.delete()
                extractDir.deleteRecursively()

                if (!extracted || !cloudflared.exists()) {
                    throw Exception("Failed to extract cloudflared binary from deb package")
                }
            }

            for (d in listOf(filesDir, usrDir, binDir, homeDir, tmpDir)) {
                d.mkdirs()
                d.setReadable(true, false)
                d.setExecutable(true, false)
                try {
                    Os.chmod(d.absolutePath, 493)
                } catch (_: Exception) {
                }
            }

            cloudflareReal.setReadable(true, false)
            cloudflaredReal.setWritable(true, true)
            cloudflaredReal.setExecutable(true, false)
            try {
                Os.chmod(cloudflaredReal.absolutePath, 493)
            } catch (_: Exception) {
            }
            try {
                Runtime.getRuntime().exec(arrayOf("chmod", "755", cloudflaredReal.absolutePath))
                    .waitFor()
            } catch (_: Exception) {
            }

            writeCloudflaredWrapper(cloudflaredFile, cloudflaredReal)
            syncCloudflaredToUbuntu(cloudflaredReal)

            _sdkState.value = _sdkState.value.copy(
                isCloudflaredInstalling = false,
                hasCloudflared = true,
                cloudflaredProgressText = "Installed successfully"
            )
            refreshState()
            android.util.Log.d(
                "MaaS",
                "[SUCCESS] cloudflared installed successfully (${cloudflaredReal.length() / 1024} KB)"
            )
            logCallback(
                LogEntry(
                    level = LogLevel.SUCCESS,
                    message = "cloudflared installed successfully (${cloudflaredReal.length() / 1024} KB)"
                )
            )
            return true
        } catch (e: Exception) {
            lastException = e
            android.util.Log.w("MaaS", "Attempt failed for $description:${e.javaClass.simpleName} - ${e.message}")
            logCallback(LogEntry(level = LogLevel.WARN, message = "Attempt failed for $description: ${e.javaClass.simpleName} - ${e.message}"))
        }
    }

    val finalError = lastException?.let { "${it.javaClass.simpleName}: ${it.message ?: "Unknown error"}" } ?: "All mirrors failed"
    _sdkState.value = _sdkState.value.copy(
        isCloudflaredInstalling = false,
        hasCloudflared = cloudflaredReal.exists() && cloudflaredReal.length() > 500_000, cloduflaredProgressText = "Failed: $finalError"
    )

    android.util.Log.e("MaaS", "[ERROR] cloudflared download failed: $finalError")
    logCallback(LogEntry(level = LogLevel.ERROR, message = "cloudflared download failed: $finalError"))
    return false
        } finally {
            isCloudflaredInstallingLock.set(false)
        }
    }
}

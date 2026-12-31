package org.denialdroid.app

import android.content.Context
import android.util.Base64
import java.security.KeyStore
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit

/** Starts actual guest binaries with our bundled ARM64 Android PRoot.
 * Fake UID is filesystem/syscall compatibility, NOT a privilege boundary. */
class LinuxRuntime(private val context: Context, val fs: RootfsManager) {
    private val libs = File(context.applicationInfo.nativeLibraryDir)
    val proot = File(libs, "libproot.so")
    private val temp = File(fs.base,"tmp").apply { mkdirs() }
    private val provision = File(fs.base,"provision").apply { mkdirs() }
    private val shm = File(fs.base,"shm").apply { mkdirs() }
    @Volatile private var current: Process? = null

    fun prepare() {
        check(proot.isFile && proot.canExecute()) { "ARM64 PRoot 未解压或无法执行：${proot.path}" }
        val loader=File(libs,"libproot_loader.so")
        check(loader.canExecute()) { "ARM64 loader 不可执行" }
        check(fs.ready) { "请先安装 Debian" }
        installGuestAsset("zimfw.zsh",false)
        // Real GNU/Linux ARM64 Rust smoke executable and Wayland transport.
        // The Android process must never System.load() either glibc binary.
        installGuestAsset("libdenialdroid_present.so",false)
        installGuestAsset("denial-present-smoke",true)
        installGuestAsset("gpu-wayland-probe",true)
        installGuestAsset("guest-gpu-probe.py",false)
        installGuestAsset("guest-app-render-policy.py",false)
        installGuestAsset("start-guest-session.sh",false)
        fs.updateDns()
        GuestAccounts.ensure(fs.root.toPath())
    }

    // The real deniald is a GNU/Linux ELF and is never loaded as JNI.
    fun prepareDenialPreview() {
        installGuestAsset("deniald-preview",true)
        installGuestAsset("install-denial-preview.sh",false)
    }

    fun installDenialPreview(emit:(String)->Unit):Int {
        prepareDenialPreview()
        val update=refreshApt(emit)
        if(update!=0)return update
        return run(true,listOf("/bin/sh","/run/denialdroid/install-denial-preview.sh"),emit,false)
    }

    fun installDenialApps(emit:(String)->Unit):Int {
        prepareDenialPreview()
        installGuestAsset("install-denial-apps.sh",false)
        if(!File(fs.root,"opt/denialdroid/official-0.7.14/bundle/lib/libapp.so").isFile){
            emit("请先安装官方 Denial Shell。")
            return 1
        }
        val update=refreshApt(emit)
        if(update!=0)return update
        return run(true,listOf("/bin/sh","/run/denialdroid/install-denial-apps.sh"),emit,false)
    }

    fun ensureGraphicsDependencies(emit:(String)->Unit, gpu:Boolean):Int {
        val packages=linkedSetOf<String>()
        if(!File(fs.root,"usr/lib/aarch64-linux-gnu/libwayland-cursor.so.0").exists())packages.add("libwayland-cursor0")
        if(!File(fs.root,"usr/lib/aarch64-linux-gnu/libwayland-egl.so.1").exists())packages.add("libwayland-egl1")
        if(!File(fs.root,"usr/bin/dbus-daemon").canExecute()||!File(fs.root,"usr/bin/dbus-run-session").canExecute())packages.add("dbus")
        if(!File(fs.root,"usr/bin/python3").canExecute())packages.add("python3-minimal")
        if(gpu){
            if(File(fs.root,"usr/share/vulkan/icd.d").listFiles()?.none { it.isFile && it.name.startsWith("lvp_icd") } != false)packages.add("mesa-vulkan-drivers")
            for((path,pkg) in listOf("libvulkan.so.1" to "libvulkan1","libzstd.so.1" to "libzstd1",
                "libelf.so.1" to "libelf1t64","libexpat.so.1" to "libexpat1","libudev.so.1" to "libudev1","libstdc++.so.6" to "libstdc++6")){
                if(!File(fs.root,"usr/lib/aarch64-linux-gnu/$path").exists())packages.add(pkg)
            }
        }
        if(packages.isEmpty())return 0
        emit("安装缺失的真实 Debian 图形依赖："+packages.joinToString(" "))
        val update=refreshApt(emit)
        if(update!=0)return update
        return run(true,listOf("/usr/bin/apt-get","install","-y","--no-install-recommends")+packages,emit,false)
    }

    fun installGuestGpu(emit:(String)->Unit):Int {
        val names=context.assets.list("")?.toSet().orEmpty()
        val required=listOf("mesa-kgsl-26.1.0.tar.gz","mesa-kgsl-26.1.0.tar.gz.sha256","install-guest-gpu.sh")
        if(!names.containsAll(required)){
            emit("来宾 GPU 驱动工件未包含，拒绝宣称 GPU 可用。")
            return 1
        }
        required.forEach{installGuestAsset(it,false)}
        return run(true,listOf("/bin/sh","/run/denialdroid/install-guest-gpu.sh"),emit,false)
    }

    fun installWsiDriver(emit:(String)->Unit):Int {
        val required=listOf("mesa-gpu-shm1.tar.gz","mesa-gpu-shm1.tar.gz.sha256","install-gpu-shm.sh")
        val names=context.assets.list("")?.toSet().orEmpty()
        if(!names.containsAll(required)){emit("Guest Wayland WSI patched driver absent; skip full GPU");return 1}
        required.forEach{installGuestAsset(it,false)}
        return run(true,listOf("/bin/sh","/run/denialdroid/install-gpu-shm.sh"),emit,false)
    }

    private fun installGuestAsset(name:String,executable:Boolean){
        val dir=provision.toPath()
        require(Files.isDirectory(dir,NOFOLLOW_LINKS)){"不安全的来宾准备目录"}
        val dest=dir.resolve(name)
        require(!Files.exists(dest,NOFOLLOW_LINKS)||Files.isRegularFile(dest,NOFOLLOW_LINKS)){"不覆盖非普通来宾文件"}
        val tmp=Files.createTempFile(dir,".denial-asset-",".tmp")
        try{
            context.assets.open(name).use{input->Files.newOutputStream(tmp).use{output->input.copyTo(output)}}
            Files.setPosixFilePermissions(tmp,PosixFilePermissions.fromString(if(executable)"rwxr-xr-x" else "rw-r--r--"))
            Files.move(tmp,dest,ATOMIC_MOVE,REPLACE_EXISTING)
        }finally{Files.deleteIfExists(tmp)}
    }

    fun environment(): Array<String> = arrayOf(
        "PATH=/system/bin", "HOME=${fs.base.absolutePath}", "TMPDIR=${temp.absolutePath}",
        "PROOT_TMP_DIR=${temp.absolutePath}", "PROOT_LOADER=${File(libs,"libproot_loader.so").absolutePath}",
        "PROOT_NO_SECCOMP=1",
        "LD_LIBRARY_PATH=${libs.absolutePath}", "ANDROID_ROOT=/system", "ANDROID_DATA=/data"
    )

    fun args(rootMode: Boolean, command: List<String>, useHome: Boolean=true, graphicsDir: File?=null): Array<String> {
        val id=if(rootMode) "0:0" else "1000:1000"
        val home=if(rootMode) "/root" else "/home/user"
        val shell=if(File(fs.root,"usr/bin/zsh").exists()) "/usr/bin/zsh" else "/bin/bash"
        val exchange=SharedFiles.directory(fs.base.toPath())
        val displayBind=if(graphicsDir!=null) listOf("--bind=${graphicsDir.absolutePath}:/run/user/1000") else emptyList()
        val displayEnv=if(graphicsDir!=null) listOf("XDG_RUNTIME_DIR=/run/user/1000","WAYLAND_DISPLAY=wayland-0","GDK_BACKEND=wayland","QT_QPA_PLATFORM=wayland") else emptyList()
        return (listOf(proot.absolutePath, "--kill-on-exit", "--link2symlink", "--sysvipc", "-L",
            "--change-id=$id", "--rootfs=${fs.root.absolutePath}",
            "--cwd=${if(useHome) home else "/"}",
            "--bind=/dev", "--bind=/proc", "--bind=/sys",
            "--bind=${provision.absolutePath}:/run/denialdroid",
            "--bind=${shm.absolutePath}:/dev/shm", "--bind=$exchange:${SharedFiles.guestPath}") + displayBind + listOf(
            "/usr/bin/env", "-i",
            "HOME=$home", "USER=${if(rootMode) "root" else "user"}", "LOGNAME=${if(rootMode) "root" else "user"}",
            "SHELL=$shell", "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "LANG=C.UTF-8", "TERM=xterm-256color", "TMPDIR=/tmp", "DEBIAN_FRONTEND=noninteractive",
            "TZ=${guestTimezone()}"
        ) + displayEnv + command).toTypedArray()
    }
    /** Use the Android device's actual timezone without touching guest files.
     * Fall back to a POSIX current-offset TZ only when the zoneinfo is missing. */
    private fun guestTimezone(): String {
        val zone=java.util.TimeZone.getDefault()
        val id=zone.id
        if(id.split('/').none{it==".."||it=="."||it.isEmpty()} &&
            id.matches(Regex("[A-Za-z0-9_+./-]+")) &&
            File(fs.root,"usr/share/zoneinfo/$id").isFile) return id
        return GuestTimezone.posixOffset(zone.getOffset(System.currentTimeMillis()))
    }

    fun shell(rootMode:Boolean): Array<String> =
        args(rootMode,listOf(if(File(fs.root,"usr/bin/zsh").exists()) "/usr/bin/zsh" else "/bin/bash","-l"),
            useHome=rootMode || File(fs.root,"home/user").isDirectory)

    fun run(rootMode:Boolean, command:List<String>, emit:(String)->Unit, useHome:Boolean=true, graphicsDir:File?=null): Int {
        check(current==null) { "Linux 命令正在执行" }
        val pb = ProcessBuilder(*args(rootMode,command,useHome,graphicsDir)).directory(fs.base).redirectErrorStream(true)
        pb.environment().clear()
        environment().forEach { val p=it.indexOf('=');pb.environment()[it.substring(0,p)]=it.substring(p+1) }
        val p=pb.start();current=p
        try {
            p.inputStream.bufferedReader().useLines { lines -> lines.forEach { line -> emit(line) } }
            return p.waitFor()
        } finally {
            try{
                if(p.isAlive){
                    p.destroy()
                    try{if(!p.waitFor(2,TimeUnit.SECONDS))p.destroyForcibly()}
                    catch(_:InterruptedException){p.destroyForcibly();Thread.currentThread().interrupt()}
                }
            }finally{current=null}
        }
    }

    fun cancel() {
        val p=current ?: return
        p.destroy()
    }

    private fun systemCaPem(): String {
        val store=KeyStore.getInstance("AndroidCAStore")
        store.load(null)
        val result=StringBuilder()
        var count=0
        val aliases=store.aliases()
        while(aliases.hasMoreElements()){
            val alias=aliases.nextElement()
            // Use Android's system trust anchors only; no user-added/interception CAs.
            if(!alias.startsWith("system:"))continue
            val der=store.getCertificate(alias)?.encoded?:continue
            result.append("-----BEGIN CERTIFICATE-----\n")
                .append(Base64.encodeToString(der,Base64.DEFAULT).trim()).append('\n')
                .append("-----END CERTIFICATE-----\n")
            count++
        }
        require(count>=10){"Android 系统 CA 读取异常，未关闭 HTTPS 安全验证"}
        return result.toString()
    }
    fun refreshApt(emit:(String)->Unit):Int {
        val pem=systemCaPem()
        var rc=100
        for(mirror in listOf(AptSources.primary,AptSources.alternate)){
            AptSources.configure(fs.root.toPath(),mirror,pem)
            emit("APT 官方 HTTPS 源: ${mirror.main} / ${mirror.security}")
            rc=run(true,listOf("/bin/sh","-c",
                "date -u; rm -f /var/lib/apt/lists/*_InRelease /var/lib/apt/lists/*_Release /var/lib/apt/lists/*_Release.gpg; apt-get -o APT::Update::Error-Mode=any update"),emit,false)
            if(rc==0)return 0
            emit("APT 索引刷新失败 (exit $rc)，如有替代官方镜像将重试。")
        }
        emit("未关闭签名或有效期验证。若仍报告 Release 过期，请检查 Android 自动日期时间与网络缓存。")
        return rc
    }

    /** First create an actual user inside Debian, then apt installs real packages.
     * Failure leaves the verified shell available; no success is fabricated. */
    fun provision(emit:(String)->Unit): Int {
        val update=refreshApt(emit)
        if(update!=0)return update
        val script = """
            set -eu
            # Account is initialized atomically by GuestAccounts before proc startup.
            test "$(id -u user)" = 1000
            export DEBIAN_FRONTEND=noninteractive
            apt-get install -y --no-install-recommends ca-certificates zsh python3 git openssh-client curl
            test -x /usr/bin/zsh
            install -d -m 700 /home/user/.zim
            install -m 644 /run/denialdroid/zimfw.zsh /home/user/.zim/zimfw.zsh
            if [ ! -e /home/user/.zimrc ]; then
              cat > /home/user/.zimrc <<'ZIMRC'
            zmodule environment
            zmodule input
            zmodule termtitle
            zmodule utility
            zmodule completion
            ZIMRC
            fi
            if [ ! -e /home/user/.zshrc ]; then
              cat > /home/user/.zshrc <<'ZSHRC'
            ZIM_HOME=${'$'}HOME/.zim
            if [[ -r ${'$'}{ZIM_HOME}/init.zsh ]]; then
              source "${'$'}{ZIM_HOME}/init.zsh"
            fi
            # Explicit command 'zimfw install' updates/install configured modules.
            source "${'$'}{ZIM_HOME}/zimfw.zsh"
            ZSHRC
            fi
            chown -R user:user /home/user/.zim /home/user/.zimrc /home/user/.zshrc || echo "PRoot 虚拟 chown 不可用，文件仍属应用 UID"
            touch /.denialdroid-provisioned
            echo "Debian 基础包安装完成"
        """.trimIndent()
        val rc=run(true,listOf("/bin/bash","-c",script),emit,false)
        if(rc!=0)return rc
        GuestAccounts.setZsh(fs.root.toPath())
        emit("正在以 Debian user 安装 Zim 模块（需要网络）")
        val zim=run(false,listOf("/usr/bin/zsh","-c","source ~/.zim/zimfw.zsh && zimfw install"),emit)
        if(zim!=0)emit("Zim 模块安装失败；Zsh 仍可用，可后续重试。退出码 $zim")
        return 0
    }

    fun ensureUser(emit:(String)->Unit):Boolean {
        GuestAccounts.ensure(fs.root.toPath())
        val result=run(true,listOf("/bin/sh","-c","test \"\$(id -u user)\" = 1000"),emit,false)
        return result==0
    }

    fun selfTest(emit:(String)->Unit): Int =
        run(true,listOf("/bin/sh","-c",
            """set -eu; echo "=== uname ==="; uname -a; echo "=== 架构 ==="; dpkg --print-architecture; echo "=== APT ==="; apt --version; echo "=== shell ==="; /bin/bash --version | head -1; echo "=== Python ==="; if command -v python3 >/dev/null; then python3 -c 'import platform;print(platform.machine(),platform.python_version());assert platform.machine()=="aarch64"'; else echo "Python 尚未安装"; exit 3; fi; echo "=== user ==="; id user; echo "=== Zsh ==="; zsh --version"""
        ),emit,false)
}

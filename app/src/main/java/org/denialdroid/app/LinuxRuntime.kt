package org.denialdroid.app

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

/** Starts actual guest binaries with our bundled ARM64 Android PRoot.
 * Fake UID is filesystem/syscall compatibility, NOT a privilege boundary. */
class LinuxRuntime(private val context: Context, val fs: RootfsManager) {
    private val libs = File(context.applicationInfo.nativeLibraryDir)
    val proot = File(libs, "libproot.so")
    private val temp = File(fs.base,"tmp").apply { mkdirs() }
    private val l2s = File(fs.base,"link2symlink").apply { mkdirs() }
    private val provision = File(fs.base,"provision").apply { mkdirs() }
    private val shm = File(fs.base,"shm").apply { mkdirs() }
    @Volatile private var current: Process? = null

    fun prepare() {
        check(proot.isFile && proot.canExecute()) { "ARM64 PRoot 未解压或无法执行：${proot.path}" }
        val loader=File(libs,"libproot_loader.so")
        check(loader.canExecute()) { "ARM64 loader 不可执行" }
        check(fs.ready) { "请先安装 Debian" }
        context.assets.open("zimfw.zsh").use { input -> File(provision,"zimfw.zsh").outputStream().use { input.copyTo(it) } }
        fs.updateDns()
    }

    fun environment(): Array<String> = arrayOf(
        "PATH=/system/bin", "HOME=${fs.base.absolutePath}", "TMPDIR=${temp.absolutePath}",
        "PROOT_TMP_DIR=${temp.absolutePath}", "PROOT_LOADER=${File(libs,"libproot_loader.so").absolutePath}",
        "PROOT_L2S_DIR=${l2s.absolutePath}", "PROOT_NO_SECCOMP=1",
        "LD_LIBRARY_PATH=${libs.absolutePath}", "ANDROID_ROOT=/system", "ANDROID_DATA=/data"
    )

    fun args(rootMode: Boolean, command: List<String>, useHome: Boolean=true, graphicsDir: File?=null): Array<String> {
        val id=if(rootMode) "0:0" else "1000:1000"
        val home=if(rootMode) "/root" else "/home/user"
        val shell=if(File(fs.root,"usr/bin/zsh").exists()) "/usr/bin/zsh" else "/bin/bash"
        val displayBind=if(graphicsDir!=null) listOf("--bind=${graphicsDir.absolutePath}:/run/user/1000") else emptyList()
        val displayEnv=if(graphicsDir!=null) listOf("XDG_RUNTIME_DIR=/run/user/1000","WAYLAND_DISPLAY=wayland-0","GDK_BACKEND=wayland","QT_QPA_PLATFORM=wayland") else emptyList()
        return (listOf(proot.absolutePath, "--kill-on-exit", "--link2symlink", "--sysvipc",
            "--change-id=$id", "--rootfs=${fs.root.absolutePath}",
            "--cwd=${if(useHome) home else "/"}",
            "--bind=/dev", "--bind=/proc", "--bind=/sys",
            "--bind=${provision.absolutePath}:/run/denialdroid",
            "--bind=${shm.absolutePath}:/dev/shm") + displayBind + listOf(
            "/usr/bin/env", "-i",
            "HOME=$home", "USER=${if(rootMode) "root" else "user"}", "LOGNAME=${if(rootMode) "root" else "user"}",
            "SHELL=$shell", "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "LANG=C.UTF-8", "TERM=xterm-256color", "TMPDIR=/tmp", "DEBIAN_FRONTEND=noninteractive"
        ) + displayEnv + command).toTypedArray()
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
            if(p.isAlive) { p.destroy(); if(!p.waitFor(2,TimeUnit.SECONDS)) p.destroyForcibly() }
            current=null
        }
    }

    fun cancel() {
        val p=current ?: return
        p.destroy()
    }

    /** First create an actual user inside Debian, then apt installs real packages.
     * Failure leaves the verified shell available; no success is fabricated. */
    fun provision(emit:(String)->Unit): Int {
        val script = """
            set -eu
            if ! id user >/dev/null 2>&1; then
              useradd -u 1000 -m -s /bin/bash -U user
            fi
            test "$(id -u user)" = 1000
            export DEBIAN_FRONTEND=noninteractive
            apt-get update
            apt-get install -y --no-install-recommends ca-certificates zsh python3 git openssh-client curl
            usermod -s /usr/bin/zsh user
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
            chown -R user:user /home/user/.zim /home/user/.zimrc /home/user/.zshrc
            touch /.denialdroid-provisioned
            echo "Debian 基础包安装完成"
        """.trimIndent()
        val rc=run(true,listOf("/bin/bash","-c",script),emit,false)
        if(rc!=0)return rc
        emit("正在以 Debian user 安装 Zim 模块（需要网络）")
        val zim=run(false,listOf("/usr/bin/zsh","-c","source ~/.zim/zimfw.zsh && zimfw install"),emit)
        if(zim!=0)emit("Zim 模块安装失败；Zsh 仍可用，可后续重试。退出码 $zim")
        return 0
    }

    fun ensureUser(emit:(String)->Unit):Boolean {
        val result=run(true,listOf("/bin/sh","-c","id user >/dev/null 2>&1 || useradd -u 1000 -m -s /bin/bash -U user; test \"\$(id -u user)\" = 1000"),emit,false)
        return result==0
    }

    fun selfTest(emit:(String)->Unit): Int =
        run(true,listOf("/bin/sh","-c",
            """set -eu; echo "=== uname ==="; uname -a; echo "=== 架构 ==="; dpkg --print-architecture; echo "=== APT ==="; apt --version; echo "=== shell ==="; /bin/bash --version | head -1; echo "=== Python ==="; if command -v python3 >/dev/null; then python3 -c 'import platform;print(platform.machine(),platform.python_version());assert platform.machine()=="aarch64"'; else echo "Python 尚未安装"; exit 3; fi; echo "=== user ==="; id user; echo "=== Zsh ==="; zsh --version"""
        ),emit,false)
}

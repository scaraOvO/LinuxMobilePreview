package org.denialdroid.app

import android.content.Context
import android.net.ConnectivityManager
import java.io.File
import java.io.InputStream
import java.net.URL
import java.net.HttpURLConnection
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

class RootfsManager(private val context: Context) {
    companion object {
        const val URL_STRING = "https://raw.githubusercontent.com/debuerreotype/docker-debian-artifacts/c6456e3451089a15330de6fa33c75d47fa1ef247/trixie/slim/oci/blobs/rootfs.tar.gz"
        const val EXPECTED_BYTES = 30284291L
        const val SHA256 = "9ecb652be573c707bd41b8b97f2597c2edd52a5ca421b966f5c8fc8a118ba6ed"
    }
    val base = File(context.filesDir,"linux").apply { mkdirs() }
    val root = File(base,"debian")
    private val staging = File(base,"debian.staging")
    private val archive = File(base,"debian.tar.gz.part")
    val ready: Boolean get() = File(root,".denialdroid-ready").isFile && File(root,"usr/bin/bash").isFile
    val provisioned: Boolean get() = File(root,".denialdroid-provisioned").isFile

    fun install(source: InputStream? = null, status:(String,Int)->Unit) {
        check(!ready) { "Debian 已安装，不覆盖现有数据" }
        check(base.usableSpace >= 1024L*1024*1024) { "至少需要 1 GiB 可用空间，安装工具还需要更多" }
        RootfsArchive.deleteTree(staging.toPath())
        archive.delete()
        var conn: HttpURLConnection? = null
        try {
            val stream = source ?: (URL(URL_STRING).openConnection() as HttpURLConnection).let { c ->
                conn = c; c.connectTimeout = 20000; c.readTimeout = 30000
                c.instanceFollowRedirects = false
                c.setRequestProperty("User-Agent","DenialDroid/0.1")
                check(c.responseCode == 200) { "下载错误 HTTP ${c.responseCode}" }
                c.inputStream
            }
            val md = MessageDigest.getInstance("SHA-256")
            var bytes=0L
            stream.use { input ->
                archive.outputStream().buffered().use { output ->
                    val buffer=ByteArray(65536)
                    while (true) {
                        if (Thread.currentThread().isInterrupted) throw InterruptedException("已取消")
                        val n=input.read(buffer); if(n<0) break
                        bytes += n; check(bytes <= EXPECTED_BYTES) { "RootFS 文件超出预期" }
                        md.update(buffer,0,n); output.write(buffer,0,n)
                        status("下载 Debian 13 ARM64 · ${bytes/1024/1024} MiB", (bytes*58/EXPECTED_BYTES).toInt())
                    }
                }
            }
            val actual=md.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            check(bytes==EXPECTED_BYTES && actual==SHA256) { "RootFS SHA-256 或长度不匹配；未解包" }
            check(staging.mkdir()) { "无法创建暂存目录" }
            archive.inputStream().buffered().use { input ->
                RootfsArchive.extractGzip(input,staging.toPath(),copyHardlinks=true) { count,size ->
                    status("解压已校验 RootFS · ${count} 项 · ${size/1024/1024} MiB", 60+(size*37/100_000_000).toInt().coerceIn(0,37))
                }
            }
            val bash=File(staging,"usr/bin/bash")
            check(bash.isFile && bash.canExecute()) { "RootFS 缺少可执行 Bash" }
            // Marker is created only after extraction and final checks.
            File(staging,".denialdroid-ready").writeText(SHA256+"\n")
            if(root.exists()) throw IllegalStateException("存在未完成的 Debian 目录；不会自动删除")
            Files.move(staging.toPath(),root.toPath(),StandardCopyOption.ATOMIC_MOVE)
            updateDns()
            status("Debian 13 ARM64 已解包",100)
        } finally {
            conn?.disconnect(); archive.delete()
            if(staging.exists()) RootfsArchive.deleteTree(staging.toPath())
        }
    }

    /** Set only guest resolver config. Never overwrite a host path through a symlink. */
    fun updateDns() {
        val etc=root.toPath().resolve("etc")
        check(Files.isDirectory(etc, NOFOLLOW_LINKS)) { "/etc 无效" }
        val path=etc.resolve("resolv.conf")
        if(Files.isSymbolicLink(path)) Files.delete(path)
        val cm=context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val dns=cm.getLinkProperties(cm.activeNetwork)?.dnsServers.orEmpty()
            .mapNotNull { it.hostAddress?.substringBefore('%') }.filter { it.matches(Regex("[0-9a-fA-F:.]+")) }.distinct()
        val servers=if(dns.isEmpty()) listOf("1.1.1.1","8.8.8.8") else dns
        Files.write(path, (servers.joinToString("\n") {"nameserver $it"}+"\n").toByteArray())
    }
}

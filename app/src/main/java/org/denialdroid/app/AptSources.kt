package org.denialdroid.app

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions

/** Only edit Debian's original official sources; never disable signature/date checks. */
object AptSources {
    data class Mirror(val main:String,val security:String)
    val primary=Mirror("https://deb.debian.org/debian","https://deb.debian.org/debian-security")
    val alternate=Mirror("https://ftp.debian.org/debian","https://security.debian.org/debian-security")
    private val mainAllowed=setOf("http://deb.debian.org/debian",primary.main,alternate.main)
    private val securityAllowed=setOf("http://deb.debian.org/debian-security",primary.security,alternate.security)

    fun replaceOfficialUris(source:String,mirror:Mirror):String {
        require(mirror==primary||mirror==alternate)
        require(source.contains("Signed-By: /usr/share/keyrings/debian-archive-keyring.pgp")){"Debian keyring 源配置与预期不同"}
        var mains=0;var securities=0
        val lines=source.lines().map { line ->
            if(!line.startsWith("URIs:"))line else {
                val old=line.substringAfter(':').trim()
                when(old) {
                    in mainAllowed -> {mains++; "URIs: ${mirror.main}"}
                    in securityAllowed -> {securities++; "URIs: ${mirror.security}"}
                    else -> throw IllegalArgumentException("检测到自定义 APT 源，不自动覆盖：$old")
                }
            }
        }
        require(mains==1&&securities==1){"官方 APT 源条目与预期不一致"}
        return lines.joinToString("\n")
    }

    private fun dir(path:Path):Path {
        require(Files.isDirectory(path,NOFOLLOW_LINKS)){"不安全的 guest APT 目录：$path"}
        return path
    }
    private fun write(path:Path,bytes:ByteArray){
        dir(path.parent)
        require(!Files.exists(path,NOFOLLOW_LINKS)||Files.isRegularFile(path,NOFOLLOW_LINKS)){"拒绝覆盖非普通文件"}
        val perms=if(Files.exists(path,NOFOLLOW_LINKS))Files.getPosixFilePermissions(path,NOFOLLOW_LINKS) else PosixFilePermissions.fromString("rw-r--r--")
        val tmp=Files.createTempFile(path.parent,".denialdroid-apt-","tmp")
        try{
            Files.write(tmp,bytes)
            Files.setPosixFilePermissions(tmp,perms)
            Files.move(tmp,path,ATOMIC_MOVE,REPLACE_EXISTING)
        }finally{Files.deleteIfExists(tmp)}
    }
    fun configure(root:Path,mirror:Mirror,systemPem:String) {
        val r=dir(root.toAbsolutePath().normalize())
        val etc=dir(r.resolve("etc"))
        val apt=dir(etc.resolve("apt"))
        val sources=dir(apt.resolve("sources.list.d"))
        val conf=dir(apt.resolve("apt.conf.d"))
        val original=sources.resolve("debian.sources")
        require(Files.isRegularFile(original,NOFOLLOW_LINKS)&&Files.size(original)<65536){"找不到普通 Debian 官方源文件"}
        val current=String(Files.readAllBytes(original),Charsets.UTF_8)
        val updated=replaceOfficialUris(current,mirror)
        require(systemPem.contains("-----BEGIN CERTIFICATE-----")&&systemPem.length>4000){"系统 CA 证书不可用"}
        val backup=apt.resolve("denialdroid-debian.sources.original")
        if(!Files.exists(backup,NOFOLLOW_LINKS))write(backup,current.toByteArray())
        write(apt.resolve("denialdroid-ca.pem"),systemPem.toByteArray())
        val policy="""
            Acquire::https::CaInfo "/etc/apt/denialdroid-ca.pem";
            Acquire::https::Verify-Peer "true";
            Acquire::https::Verify-Host "true";
            Acquire::https::No-Cache "true";
            Acquire::http::No-Cache "true";
            Acquire::http::Max-Age "0";
            Acquire::https::Max-Age "0";
            Acquire::Check-Valid-Until "true";
            Acquire::Check-Date "true";
            Acquire::Retries "2";
        """.trimIndent()+"\n"
        write(conf.resolve("99denialdroid-https"),policy.toByteArray())
        write(original,updated.toByteArray())
    }
}

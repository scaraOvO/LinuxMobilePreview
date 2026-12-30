package org.denialdroid.app

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions
import java.time.LocalDate

/**
 * Initialize ONLY the app-private Debian passwd/group database before any
 * guest session. Android's link(2) restrictions conflict with shadow's
 * hard-link lock algorithm; never run useradd/usermod for the default account.
 * No Android UID, account, password, or system file is changed.
 */
object GuestAccounts {
    private fun rootDir(root:Path):Path {
        val r=root.toAbsolutePath().normalize()
        require(Files.isDirectory(r,NOFOLLOW_LINKS)){"RootFS 不是普通目录"}
        return r
    }
    private fun file(root:Path,name:String):Path {
        val etc=root.resolve("etc")
        require(Files.isDirectory(etc,NOFOLLOW_LINKS)){"Guest /etc 不是普通目录"}
        val f=etc.resolve(name)
        require(Files.isRegularFile(f,NOFOLLOW_LINKS)){"Guest /etc/$name 不是普通文件"}
        return f
    }
    private fun lines(p:Path):MutableList<String> {
        require(Files.size(p)<1_000_000){"Guest account file too large"}
        return Files.readAllLines(p,UTF_8).toMutableList()
    }
    private fun replace(p:Path,l:List<String>) {
        val permissions=Files.getPosixFilePermissions(p,NOFOLLOW_LINKS)
        val tmp=Files.createTempFile(p.parent,".denialdroid-account-",".tmp")
        try{
            Files.write(tmp,(l.joinToString("\n").trimEnd('\n')+"\n").toByteArray(UTF_8))
            Files.setPosixFilePermissions(tmp,permissions)
            Files.move(tmp,p,ATOMIC_MOVE,REPLACE_EXISTING)
        }finally{Files.deleteIfExists(tmp)}
    }
    private fun ensureRecord(p:Path,name:String,record:String,check:(List<String>)->Boolean) {
        val l=lines(p)
        val matches=l.filter{it.substringBefore(':')==name}
        require(matches.size<=1){"Guest $name has duplicate account record"}
        if(matches.isNotEmpty()){
            require(check(matches.single().split(':'))){"Existing guest $name record conflicts with default"}
            return
        }
        l.add(record);replace(p,l)
    }
    fun ensure(root:Path) {
        val r=rootDir(root)
        val passwd=file(r,"passwd")
        val group=file(r,"group")
        val shadow=file(r,"shadow")
        val gshadow=file(r,"gshadow")
        val existing=lines(passwd).map{it.split(':')}
        require(existing.none{it.size>=4&&it[2]=="1000"&&it[0]!="user"}){"Guest UID 1000 already belongs to another user"}
        val groups=lines(group).map{it.split(':')}
        require(groups.none{it.size>=3&&it[2]=="1000"&&it[0]!="user"}){"Guest GID 1000 already belongs to another group"}
        // Idempotent: create group and locked shadow records first, passwd last.
        ensureRecord(group,"user","user:x:1000:"){it.size>=4&&it[2]=="1000"}
        ensureRecord(gshadow,"user","user:!::"){it.size>=4}
        val day=LocalDate.now().toEpochDay().coerceAtLeast(1)
        ensureRecord(shadow,"user","user:!:$day:0:99999:7:::"){it.size>=9}
        ensureRecord(passwd,"user","user:x:1000:1000:DenialDroid user:/home/user:/bin/bash"){
            it.size==7&&it[2]=="1000"&&it[3]=="1000"&&it[5]=="/home/user"
        }
        val home=r.resolve("home")
        if(!Files.exists(home,NOFOLLOW_LINKS))Files.createDirectory(home)
        require(Files.isDirectory(home,NOFOLLOW_LINKS)){"Guest /home 不是普通目录"}
        val user=home.resolve("user")
        if(!Files.exists(user,NOFOLLOW_LINKS)){
            Files.createDirectory(user)
            Files.setPosixFilePermissions(user,PosixFilePermissions.fromString("rwx------"))
        }
        require(Files.isDirectory(user,NOFOLLOW_LINKS)){"Guest /home/user 不是普通目录"}
    }
    fun setZsh(root:Path) {
        val r=rootDir(root)
        val zsh=r.resolve("usr/bin/zsh")
        require(Files.isRegularFile(zsh,NOFOLLOW_LINKS)||Files.isSymbolicLink(zsh)){"Zsh 尚未安装"}
        val p=file(r,"passwd");val l=lines(p);var found=false
        for(i in l.indices){
            val f=l[i].split(':').toMutableList()
            if(f.firstOrNull()!="user")continue
            require(f.size==7&&f[2]=="1000"&&f[3]=="1000"){"Unexpected user ID"}
            if(f[6]!="/usr/bin/zsh"){f[6]="/usr/bin/zsh";l[i]=f.joinToString(":");found=true}
        }
        if(found)replace(p,l)
    }
}

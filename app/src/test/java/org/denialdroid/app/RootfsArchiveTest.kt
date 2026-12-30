package org.denialdroid.app
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.junit.Test
import org.junit.Assert.*
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Paths
import java.util.zip.GZIPOutputStream
class RootfsArchiveTest {
    private fun archive(vararg files:Pair<TarArchiveEntry,ByteArray>):ByteArray {
        val bytes=ByteArrayOutputStream()
        TarArchiveOutputStream(GZIPOutputStream(bytes)).use { out ->
            files.forEach { (entry,content)->
                entry.size=content.size.toLong();out.putArchiveEntry(entry);out.write(content);out.closeArchiveEntry()
            }
        }
        return bytes.toByteArray()
    }
    @Test fun validTarAndSymlink(){
        val root=Files.createTempDirectory("dd")
        try {
            val file=TarArchiveEntry("./usr/bin/bash").apply{mode=493}
            val link=TarArchiveEntry("./bin",TarConstants.LF_SYMLINK).apply{linkName="usr/bin"}
            val hard=TarArchiveEntry("./usr/bin/bash2",TarConstants.LF_LINK).apply{linkName="./usr/bin/bash"}
            RootfsArchive.extractGzip(archive(file to byteArrayOf(1,2,3),hard to byteArrayOf(),link to byteArrayOf()).inputStream(),root)
            assertArrayEquals(byteArrayOf(1,2,3),Files.readAllBytes(root.resolve("usr/bin/bash")))
            assertTrue(Files.isSameFile(root.resolve("usr/bin/bash"),root.resolve("usr/bin/bash2")))
            assertEquals(Paths.get("usr/bin"),Files.readSymbolicLink(root.resolve("bin")))
        } finally { RootfsArchive.deleteTree(root) }
    }
    @Test fun officialDebianArchive(){
        val source=System.getenv("DENIALDROID_TEST_ROOTFS")?.let{java.io.File(it)}
        org.junit.Assume.assumeTrue(source?.isFile==true)
        val archiveFile=source!!
        val hash=java.security.MessageDigest.getInstance("SHA-256")
        archiveFile.inputStream().use { input ->
            val b=ByteArray(65536);while(true){val n=input.read(b);if(n<0)break;hash.update(b,0,n)}
        }
        assertEquals("9ecb652be573c707bd41b8b97f2597c2edd52a5ca421b966f5c8fc8a118ba6ed",hash.digest().joinToString(""){"%02x".format(it.toInt() and 255)})
        val root=Files.createTempDirectory("denial-debian")
        try {
            archiveFile.inputStream().use{RootfsArchive.extractGzip(it,root,copyHardlinks=true)}
            for(name in listOf("usr/bin/bash","usr/bin/apt","usr/bin/uname","usr/bin/dpkg")){
                val f=root.resolve(name)
                assertTrue(Files.isExecutable(f))
                val head=Files.newInputStream(f).use{it.readNBytes(20)}
                assertEquals(0x7f,head[0].toInt())
                assertEquals("ELF",String(head,1,3))
                assertEquals(2,head[4].toInt()) // ELF64
                assertEquals(183,head[18].toInt() and 255) // EM_AARCH64
            }
            assertTrue(Files.isSymbolicLink(root.resolve("bin")))
            // Real archive carries perl as a hardlink; Android copy mode must keep both usable.
            val perl=root.resolve("usr/bin/perl")
            val original=root.resolve("usr/bin/perl5.40.1")
            assertTrue(Files.isExecutable(perl));assertTrue(Files.isExecutable(original))
            assertArrayEquals(Files.readAllBytes(original),Files.readAllBytes(perl))
            assertFalse(Files.isSameFile(original,perl))
            assertTrue(String(Files.readAllBytes(root.resolve("etc/debian_version"))).startsWith("13"))
            val passwd=root.resolve("etc/passwd");val perms=Files.getPosixFilePermissions(passwd)
            GuestAccounts.ensure(root); GuestAccounts.ensure(root)
            assertEquals(1,Files.readAllLines(passwd).count{it.startsWith("user:x:1000:1000:")})
            assertEquals(1,Files.readAllLines(root.resolve("etc/group")).count{it=="user:x:1000:"})
            assertTrue(Files.isDirectory(root.resolve("home/user")))
            assertEquals(perms,Files.getPosixFilePermissions(passwd))
        } finally {RootfsArchive.deleteTree(root)}
    }
    @Test fun traversalRejected(){
        val root=Files.createTempDirectory("dd")
        try{
            listOf("../outside","/absolute","x/../../outside","x\\outside").forEach{
                try { RootfsArchive.safePath(root,it);fail("accepted $it") }catch(_:IllegalArgumentException){}
            }
        } finally { RootfsArchive.deleteTree(root) }
    }
    @Test fun symlinkParentIsNotFollowed(){
        val root=Files.createTempDirectory("dd")
        val outside=Files.createTempDirectory("dd-out")
        try {
            val link=TarArchiveEntry("external",TarConstants.LF_SYMLINK).apply{linkName=outside.toString()}
            val file=TarArchiveEntry("external/bad")
            try { RootfsArchive.extractGzip(archive(link to byteArrayOf(),file to byteArrayOf(1)).inputStream(),root);fail("conflicting parent accepted") }catch(_:IllegalArgumentException){}
            assertFalse(Files.exists(outside.resolve("bad")))
        } finally { RootfsArchive.deleteTree(root);RootfsArchive.deleteTree(outside) }
    }
    @Test fun maliciousHardlinkRejected(){
        val root=Files.createTempDirectory("dd")
        try{
            val bad=TarArchiveEntry("bad",TarConstants.LF_LINK).apply{linkName="../outside"}
            try{RootfsArchive.extractGzip(archive(bad to byteArrayOf()).inputStream(),root);fail("escape permitted")}catch(_:IllegalArgumentException){}
        } finally {RootfsArchive.deleteTree(root)}
    }
}

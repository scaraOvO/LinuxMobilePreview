package org.denialdroid.app

import org.junit.Test
import org.junit.Assert.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

class GuestAccountsTest {
    private fun fixture():Path {
        val r=Files.createTempDirectory("denial-accounts")
        val etc=Files.createDirectory(r.resolve("etc"))
        Files.write(etc.resolve("passwd"),"root:x:0:0:root:/root:/bin/bash\n".toByteArray())
        Files.write(etc.resolve("group"),"root:x:0:\n".toByteArray())
        Files.write(etc.resolve("shadow"),"root:*:20000:0:99999:7:::\n".toByteArray())
        Files.write(etc.resolve("gshadow"),"root:*::\n".toByteArray())
        Files.setPosixFilePermissions(etc.resolve("shadow"),PosixFilePermissions.fromString("rw-r-----"))
        return r
    }
    @Test fun createAndRepairWithoutHardLinks(){
        val root=fixture()
        try {
            GuestAccounts.ensure(root);GuestAccounts.ensure(root)
            assertEquals(listOf("root:x:0:0:root:/root:/bin/bash","user:x:1000:1000:DenialDroid user:/home/user:/bin/bash"),Files.readAllLines(root.resolve("etc/passwd")))
            assertEquals(PosixFilePermissions.fromString("rw-r-----"),Files.getPosixFilePermissions(root.resolve("etc/shadow")))
            assertTrue(Files.isDirectory(root.resolve("home/user")))
            assertTrue(Files.readAllLines(root.resolve("etc/shadow")).last().startsWith("user:!:"))
            Files.createDirectories(root.resolve("usr/bin"))
            Files.write(root.resolve("usr/bin/zsh"),byteArrayOf(1))
            GuestAccounts.setZsh(root)
            assertTrue(Files.readAllLines(root.resolve("etc/passwd")).last().endsWith("/usr/bin/zsh"))
            GuestAccounts.ensure(root)
            assertTrue(Files.readAllLines(root.resolve("etc/passwd")).last().endsWith("/usr/bin/zsh"))
        }finally{RootfsArchive.deleteTree(root)}
    }
    @Test fun conflictingUidIsRefused(){
        val root=fixture()
        try{
            Files.write(root.resolve("etc/passwd"),"other:x:1000:1000:Other:/home/other:/bin/bash\n".toByteArray(),java.nio.file.StandardOpenOption.APPEND)
            try{GuestAccounts.ensure(root);fail("UID reused")}catch(_:IllegalArgumentException){}
            assertFalse(Files.readAllLines(root.resolve("etc/passwd")).any{it.startsWith("user:")})
        }finally{RootfsArchive.deleteTree(root)}
    }
    @Test fun neverFollowSymlinkAccountFile(){
        val root=fixture();val outside=Files.createTempFile("outside-passwd",".txt")
        try{
            Files.write(outside,"do not change".toByteArray())
            Files.delete(root.resolve("etc/passwd"));Files.createSymbolicLink(root.resolve("etc/passwd"),outside)
            try{GuestAccounts.ensure(root);fail("Guest passwd symlink accepted")}catch(_:IllegalArgumentException){}
            assertEquals("do not change",String(Files.readAllBytes(outside)))
        }finally{RootfsArchive.deleteTree(root);Files.deleteIfExists(outside)}
    }
}

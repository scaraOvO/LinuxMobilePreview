package org.denialdroid.app
import org.junit.Test
import org.junit.Assert.*
import java.io.ByteArrayOutputStream
import java.nio.file.Files
class SharedFilesTest {
    @Test fun importExportWithoutOverwrite(){
        val root=Files.createTempDirectory("share-test")
        try {
            val a=SharedFiles.importFile(root,"../文档.txt","one".byteInputStream())
            val b=SharedFiles.importFile(root,"../文档.txt","two".byteInputStream())
            assertNotEquals(a,b);assertFalse(a.contains('/'))
            assertEquals(2,SharedFiles.list(root).size)
            val out=ByteArrayOutputStream()
            SharedFiles.exportFile(root,a,out)
            assertEquals("one",out.toString("UTF-8"))
        } finally { root.toFile().deleteRecursively() }
    }
    @Test fun rejectLinksAndTraversal(){
        val root=Files.createTempDirectory("share-test")
        try {
            val dir=SharedFiles.directory(root)
            val secret=Files.write(root.resolve("private"),byteArrayOf(9))
            Files.createSymbolicLink(dir.resolve("link"),secret)
            assertTrue(SharedFiles.list(root).isEmpty())
            for(n in listOf("link","../private","/etc/passwd")){
                var rejected=false
                try{SharedFiles.exportFile(root,n,ByteArrayOutputStream())}catch(_:IllegalArgumentException){rejected=true}
                assertTrue(n,rejected)
            }
        } finally { root.toFile().deleteRecursively() }
    }

    @Test fun nestedManagerOperationsStayInLocation(){
        val root=Files.createTempDirectory("share-test")
        try {
            SharedFiles.createFolder(root,emptyList(),"Docs")
            SharedFiles.createFolder(root,listOf("Docs"),"子目录")
            val location=listOf("Docs","子目录")
            val filename=SharedFiles.importFile(root,location,"hello.txt","nested".byteInputStream())
            assertEquals("hello.txt",filename)
            assertEquals(listOf("Docs"),SharedFiles.entries(root).map { it.name })
            assertTrue(SharedFiles.entries(root).single().directory)
            val entry=SharedFiles.entries(root,location).single()
            assertFalse(entry.directory)
            assertEquals(6L,entry.size)
            SharedFiles.rename(root,location,"hello.txt","renamed.txt")
            val out=ByteArrayOutputStream()
            SharedFiles.exportFile(root,location,"renamed.txt",out)
            assertEquals("nested",out.toString("UTF-8"))
            try {
                SharedFiles.delete(root,listOf("Docs"),"子目录")
                fail("nonempty folder deletion must not succeed")
            } catch(_: java.nio.file.DirectoryNotEmptyException) {}
            SharedFiles.delete(root,location,"renamed.txt")
            SharedFiles.delete(root,listOf("Docs"),"子目录")
            SharedFiles.rename(root,emptyList(),"Docs","Archives")
            assertEquals("Archives",SharedFiles.entries(root).single().name)
            SharedFiles.delete(root,emptyList(),"Archives")
            assertTrue(SharedFiles.entries(root).isEmpty())
        } finally { root.toFile().deleteRecursively() }
    }
    @Test fun rejectNestedLinksAndCollisions(){
        val root=Files.createTempDirectory("share-test")
        try {
            val dir=SharedFiles.directory(root)
            val outside=Files.createDirectory(root.resolve("outside"))
            Files.write(outside.resolve("secret.txt"), "secret".toByteArray())
            Files.createSymbolicLink(dir.resolve("trap"),outside)
            SharedFiles.createFolder(root,emptyList(),"normal")
            Files.createSymbolicLink(dir.resolve("normal").resolve("escape"),outside)
            val loc=listOf("normal")
            SharedFiles.importFile(root,loc,"first.txt","one".byteInputStream())
            SharedFiles.importFile(root,loc,"second.txt","two".byteInputStream())
            try {
                SharedFiles.rename(root,loc,"first.txt","second.txt")
                fail("rename must refuse duplicate destination")
            } catch(_: IllegalArgumentException) {}
            try {
                SharedFiles.createFolder(root,loc,"second.txt")
                fail("mkdir must refuse duplicate destination")
            } catch(_: IllegalArgumentException) {}
            for(unsafe in listOf(listOf("trap"),listOf(".."),listOf("normal","escape"),listOf("/outside"))){
                val denied=runCatching { SharedFiles.importFile(root,unsafe,"created.txt","bad".byteInputStream()) }.isFailure
                assertTrue(unsafe.toString(),denied)
            }
            assertFalse(Files.exists(outside.resolve("created.txt")))
            assertEquals("secret",String(Files.readAllBytes(outside.resolve("secret.txt")),Charsets.UTF_8))
            assertEquals(listOf("first.txt","second.txt"),SharedFiles.entries(root,loc).map { it.name })
            val out=ByteArrayOutputStream()
            SharedFiles.exportFile(root,loc,"second.txt",out)
            assertEquals("two",out.toString("UTF-8"))
        } finally { root.toFile().deleteRecursively() }
    }
    @Test fun failedSafReadDoesNotLeavePartialFileAndLongUnicodeNamesFit(){
        val root=Files.createTempDirectory("share-test")
        try {
            val broken=object:java.io.InputStream(){
                override fun read():Int=throw java.io.IOException("broken document")
            }
            assertTrue(runCatching { SharedFiles.importFile(root,"partial.txt",broken) }.isFailure)
            assertTrue(SharedFiles.entries(root).isEmpty())
            assertTrue(Files.list(root).use { paths -> paths.noneMatch { it.fileName.toString().startsWith(".share-transfer") } })
            val raw="📁".repeat(100)+".txt"
            val saved=SharedFiles.importFile(root,raw,"ok".byteInputStream())
            assertTrue(saved.toByteArray(Charsets.UTF_8).size<=220)
            assertTrue(saved.endsWith(".txt"))
            assertEquals("example.txt",SharedFiles.name(" . .example.txt "))
            assertEquals(saved,SharedFiles.entries(root).single().name)
        } finally { root.toFile().deleteRecursively() }
    }
}

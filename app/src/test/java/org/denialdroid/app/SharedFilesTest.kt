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
}

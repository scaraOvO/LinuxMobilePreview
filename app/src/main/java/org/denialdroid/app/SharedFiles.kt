package org.denialdroid.app

import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ

/** Explicit user-selected SAF transfers through a private flat exchange directory.
 * Never follow a guest-created symlink or overwrite an existing guest file. */
object SharedFiles {
    const val guestPath = "/mnt/denialdroid"
    fun directory(base: Path): Path {
        val dir=base.resolve("shared-files")
        Files.createDirectories(dir)
        require(Files.isDirectory(dir,NOFOLLOW_LINKS)) { "共享目录不是普通目录" }
        return dir
    }
    fun name(raw: String?): String {
        val safe=raw.orEmpty().replace(Regex("[/\\\\\\p{Cntrl}]"),"_").trim()
            .take(100).trim().trimStart('.')
        return if(safe.isBlank()) "file" else safe
    }
    fun list(base: Path): List<String> = Files.newDirectoryStream(directory(base)).use { items ->
        items.filter { Files.isRegularFile(it,NOFOLLOW_LINKS) && !it.fileName.toString().startsWith(".") }
            .map { it.fileName.toString() }.sorted()
    }
    fun importFile(base: Path, raw: String?, src: InputStream): String {
        val dir=directory(base)
        val tmp=Files.createTempFile(base,".share-transfer-",".tmp")
        try {
            Files.newOutputStream(tmp).use { out -> src.copyTo(out) }
            val original=name(raw)
            for(i in 0..9999) {
                val candidate=if(i==0) original else "$i-$original"
                val dest=dir.resolve(candidate)
                try { Files.move(tmp,dest);return candidate }
                catch(_:java.nio.file.FileAlreadyExistsException) {}
            }
            error("共享目录文件名冲突过多")
        } finally { Files.deleteIfExists(tmp) }
    }
    fun exportFile(base: Path, selected: String, dest: OutputStream) {
        require(selected.isNotBlank() && selected!="." && selected!=".." &&
                !selected.contains('/') && !selected.contains('\\') && !selected.startsWith(".")) { "无效文件名" }
        val file=directory(base).resolve(selected)
        require(Files.isRegularFile(file,NOFOLLOW_LINKS)) { "仅允许导出普通文件" }
        Files.newInputStream(file,READ,NOFOLLOW_LINKS).use { it.copyTo(dest) }
    }
}

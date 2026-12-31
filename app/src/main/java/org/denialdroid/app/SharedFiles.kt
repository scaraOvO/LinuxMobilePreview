package org.denialdroid.app

import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.Channels
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.OpenOption
import java.nio.file.Path
import java.nio.file.SecureDirectoryStream
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributeView
import java.nio.file.attribute.BasicFileAttributes

/** User-selected SAF transfers within the existing private Linux exchange mount.
 * Directory handles are opened relative to their parent using NOFOLLOW_LINKS:
 * neither a nested symlink nor a substituted ancestor is followed by an operation.
 * This is a convenience boundary, not a sandbox for hostile same-UID guest code. */
object SharedFiles {
    const val guestPath = "/mnt/denialdroid"
    private const val exchangeName = "shared-files"

    data class Entry(val name: String, val directory: Boolean, val size: Long, val modified: Long)

    fun directory(base: Path): Path {
        val dir = base.resolve(exchangeName)
        Files.createDirectories(dir)
        require(Files.isDirectory(dir, NOFOLLOW_LINKS)) { "共享目录不是普通目录" }
        return dir
    }

    private fun valid(raw: String): Boolean =
        raw.isNotBlank() && raw != "." && raw != ".." && !raw.startsWith(".") &&
                raw.none { it == '/' || it == '\\' || Character.isISOControl(it) } &&
                raw.toByteArray(Charsets.UTF_8).size <= 255

    private fun component(base: Path, raw: String): Path {
        require(valid(raw)) { "无效文件名或目录名" }
        return base.fileSystem.getPath(raw)
    }

    fun name(raw: String?): String {
        val cleaned = raw.orEmpty().map { if(it == '/' || it == '\\' || Character.isISOControl(it)) '_' else it }
            .joinToString("").trim().trimStart { it == '.' || it.isWhitespace() }
        // Leave room for duplicate prefixes and preserve common file extensions.
        val suffix = cleaned.lastIndexOf('.').takeIf { it > 0 }?.let { cleaned.substring(it) }
            ?.takeIf { it.toByteArray(Charsets.UTF_8).size <= 32 }.orEmpty()
        var stem = if(suffix.isEmpty()) cleaned else cleaned.dropLast(suffix.length)
        val budget=220-suffix.toByteArray(Charsets.UTF_8).size
        while (stem.toByteArray(Charsets.UTF_8).size > budget) {
            stem = stem.dropLast(if(stem.length > 1 && Character.isSurrogatePair(stem[stem.length-2],stem.last())) 2 else 1)
        }
        return stem.trim().ifBlank { "file" } + suffix
    }

    private fun <T> withBase(base: Path, action: (SecureDirectoryStream<Path>) -> T): T {
        directory(base)
        Files.newDirectoryStream(base).use { stream ->
            val secure = stream as? SecureDirectoryStream<Path>
                ?: error("此设备不支持安全目录操作")
            return action(secure)
        }
    }

    private fun <T> withDirectory(base: Path, location: List<String>,
                                  action: (SecureDirectoryStream<Path>) -> T): T = withBase(base) { host ->
        host.newDirectoryStream(base.fileSystem.getPath(exchangeName), NOFOLLOW_LINKS).use { root ->
            val opened = ArrayList<SecureDirectoryStream<Path>>()
            try {
                var current = root
                for(part in location) {
                    val child = current.newDirectoryStream(component(base, part), NOFOLLOW_LINKS)
                    opened.add(child)
                    current = child
                }
                action(current)
            } finally {
                for(stream in opened.asReversed()) stream.close()
            }
        }
    }

    private fun attributes(dir: SecureDirectoryStream<Path>, child: Path): BasicFileAttributes? =
        try { dir.getFileAttributeView(child, BasicFileAttributeView::class.java, NOFOLLOW_LINKS).readAttributes() }
        catch(_: NoSuchFileException) { null }

    fun entries(base: Path, location: List<String> = emptyList()): List<Entry> =
        withDirectory(base, location) { dir ->
            dir.mapNotNull { child ->
                val filename = child.fileName.toString()
                if(!valid(filename)) return@mapNotNull null
                val attr = attributes(dir, child.fileName) ?: return@mapNotNull null
                if(!attr.isDirectory && !attr.isRegularFile) return@mapNotNull null
                Entry(filename, attr.isDirectory, if(attr.isDirectory) 0 else attr.size(), attr.lastModifiedTime().toMillis())
            }.sortedWith(compareBy<Entry> { !it.directory }.thenBy { it.name.lowercase(java.util.Locale.ROOT) }.thenBy { it.name })
        }

    // Kept for existing callers: list only ordinary files at the exchange root.
    fun list(base: Path): List<String> = entries(base).filter { !it.directory }.map { it.name }.sorted()

    fun importFile(base: Path, raw: String?, src: InputStream): String = importFile(base, emptyList(), raw, src)

    fun importFile(base: Path, location: List<String>, raw: String?, src: InputStream): String {
        directory(base)
        // Finish reading SAF first. A failed download never truncates an existing guest file.
        val temp = Files.createTempFile(base, ".share-transfer-", ".tmp")
        try {
            Files.newOutputStream(temp).use { out -> src.copyTo(out) }
            val original = name(raw)
            return withDirectory(base, location) { dir ->
                for(i in 0..9999) {
                    val candidate = if(i == 0) original else "$i-$original"
                    val child = component(base, candidate)
                    val channel = try {
                        dir.newByteChannel(child, setOf<OpenOption>(CREATE_NEW, WRITE, NOFOLLOW_LINKS))
                    } catch(_: FileAlreadyExistsException) { continue }
                    var created: Any? = null
                    try {
                        channel.use { ch ->
                            created = attributes(dir, child)?.fileKey()
                            Channels.newOutputStream(ch).use { out -> Files.newInputStream(temp).use { it.copyTo(out) } }
                        }
                        return@withDirectory candidate
                    } catch(e: Exception) {
                        // A concurrent guest replacement must not be removed.
                        if(created != null && attributes(dir, child)?.fileKey() == created) {
                            try { dir.deleteFile(child) } catch(_: Exception) {}
                        }
                        throw e
                    }
                }
                error("共享目录文件名冲突过多")
            }
        } finally { Files.deleteIfExists(temp) }
    }

    fun exportFile(base: Path, selected: String, dest: OutputStream) =
        exportFile(base, emptyList(), selected, dest)

    fun exportFile(base: Path, location: List<String>, selected: String, dest: OutputStream) {
        withDirectory(base, location) { dir ->
            val child = component(base, selected)
            require(attributes(dir, child)?.isRegularFile == true) { "仅允许导出普通文件" }
            dir.newByteChannel(child, setOf<OpenOption>(READ, NOFOLLOW_LINKS)).use { ch ->
                Channels.newInputStream(ch).use { it.copyTo(dest) }
            }
        }
    }

    fun createFolder(base: Path, location: List<String>, raw: String) {
        val target = component(base, raw)
        withBase(base) { host ->
            val temp = Files.createTempDirectory(base, ".share-dir-")
            try {
                withDirectory(base, location) { dir ->
                    require(attributes(dir, target) == null) { "已存在同名文件或目录" }
                    // SecureDirectoryStream provides renameat (not mkdirat). Move an empty,
                    // private staging directory into the already pinned destination.
                    host.move(temp.fileName, dir, target)
                }
            } finally { Files.deleteIfExists(temp) }
        }
    }

    fun rename(base: Path, location: List<String>, old: String, raw: String) {
        val from = component(base, old)
        val to = component(base, raw)
        if(from == to) return
        withDirectory(base, location) { dir ->
            val attr = attributes(dir, from)
            require(attr != null && (attr.isRegularFile || attr.isDirectory)) { "仅允许重命名普通文件或目录" }
            require(attributes(dir, to) == null) { "已存在同名文件或目录" }
            dir.move(from, dir, to)
        }
    }

    /** Empty directories only: recursive deletion would be too surprising for an exchange UI. */
    fun delete(base: Path, location: List<String>, raw: String) {
        val child = component(base, raw)
        withDirectory(base, location) { dir ->
            val attr = attributes(dir, child)
            require(attr != null && (attr.isRegularFile || attr.isDirectory)) { "仅允许删除普通文件或空目录" }
            if(attr.isDirectory) dir.deleteDirectory(child) else dir.deleteFile(child)
        }
    }
}

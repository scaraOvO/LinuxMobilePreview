package org.denialdroid.app

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.PosixFilePermission
import java.util.zip.GZIPInputStream

/** Extract only a pinned rootfs, never follow an archive-created symlink.
 *  Linux uid/gid and setuid bits deliberately are not installed on Android. */
object RootfsArchive {
    private const val MAX_BYTES = 1_300_000_000L
    private const val MAX_ENTRIES = 200_000
    private data class Link(val path: Path, val target: String, val mode: Int)

    fun safePath(root: Path, name: String): Path {
        require(name.length <= 4096 && !name.contains('\u0000') && !name.contains('\\')) { "Invalid archive path" }
        require(!name.startsWith("/") && !name.split('/').contains("..")) { "Unsafe archive path: $name" }
        val resolved = root.resolve(name).normalize()
        require(resolved.startsWith(root)) { "Archive path escapes root" }
        return resolved
    }

    private fun directories(root: Path, dir: Path) {
        require(dir.startsWith(root))
        var here = root
        for (part in root.relativize(dir)) {
            here = here.resolve(part)
            if (Files.exists(here, NOFOLLOW_LINKS)) require(Files.isDirectory(here, NOFOLLOW_LINKS)) {
                "Archive parent is not a directory: $here"
            } else Files.createDirectory(here)
        }
    }

    private fun mode(path: Path, n: Int, isDir: Boolean = false) {
        val bits = n and 511 // never give real setuid/setgid/sticky capabilities
        val flags = PosixFilePermission.values()
        val out = mutableSetOf<PosixFilePermission>()
        for (i in flags.indices) if ((bits and (1 shl (8 - i))) != 0) out.add(flags[i])
        // All files owned by Android app. Keep directories traversable for the owner.
        if (isDir) { out.add(PosixFilePermission.OWNER_READ); out.add(PosixFilePermission.OWNER_WRITE); out.add(PosixFilePermission.OWNER_EXECUTE) }
        Files.setPosixFilePermissions(path, out)
    }

    fun extractGzip(input: InputStream, target: Path, copyHardlinks: Boolean = false, progress: (Int, Long) -> Unit = { _, _ -> }) {
        val root = target.toAbsolutePath().normalize()
        require(Files.isDirectory(root, NOFOLLOW_LINKS)) { "Staging directory must exist" }
        require(Files.list(root).use { !it.findAny().isPresent }) { "Staging directory must be empty" }
        val syms = mutableListOf<Link>()
        val hard = mutableListOf<Link>()
        val dirs = linkedMapOf<Path,Int>()
        val names = mutableSetOf<Path>()
        var count = 0
        var total = 0L
        TarArchiveInputStream(GZIPInputStream(input, 65536)).use { tar ->
            while (true) {
                val e = tar.nextTarEntry ?: break
                if (Thread.currentThread().isInterrupted) throw InterruptedException("Extraction cancelled")
                require(++count <= MAX_ENTRIES) { "Too many tar entries" }
                val p = safePath(root, e.name)
                if (p == root) { require(e.isDirectory); continue }
                require(names.add(p)) { "Duplicate archive path: ${e.name}" }
                directories(root, p.parent)
                when {
                    e.isDirectory -> {
                        directories(root, p)
                        dirs[p] = e.mode
                    }
                    e.isSymbolicLink -> {
                        require(e.linkName.isNotEmpty() && e.linkName.length <= 4096 && !e.linkName.contains('\u0000'))
                        syms.add(Link(p, e.linkName, e.mode))
                    }
                    e.isLink -> {
                        safePath(root,e.linkName)
                        hard.add(Link(p,e.linkName,e.mode))
                    }
                    e.isFile -> {
                        require(e.size in 0..MAX_BYTES && total <= MAX_BYTES - e.size)
                        require(!Files.exists(p,NOFOLLOW_LINKS)) { "Existing archive target" }
                        var written = 0L
                        Files.newOutputStream(p,java.nio.file.StandardOpenOption.CREATE_NEW).use { out ->
                            val buffer = ByteArray(65536)
                            while (true) {
                                if (Thread.currentThread().isInterrupted) throw InterruptedException("Extraction cancelled")
                                val n = tar.read(buffer)
                                if (n < 0) break
                                out.write(buffer,0,n)
                                written += n
                                require(written <= e.size) { "Archive entry overflow" }
                            }
                        }
                        require(written == e.size) { "Truncated tar file: ${e.name}" }
                        mode(p,e.mode); total += written
                    }
                    // /dev is provided by Android via PRoot binds, never mknod.
                    e.isCharacterDevice || e.isBlockDevice || e.isFIFO -> {
                        require(p.startsWith(root.resolve("dev"))) { "Unexpected archive special file" }
                    }
                    else -> throw IllegalArgumentException("Unsupported tar entry ${e.name}")
                }
                if (count % 100 == 0) progress(count, total)
            }
        }
        while (hard.isNotEmpty()) {
            var made = false
            val it = hard.iterator()
            while (it.hasNext()) {
                val h = it.next()
                val real = safePath(root,h.target)
                if (Files.isRegularFile(real,NOFOLLOW_LINKS)) {
                    directories(root,h.path.parent)
                    require(!Files.exists(h.path,NOFOLLOW_LINKS))
                    // Android SELinux/OEM policies may reject link(2) even inside
                    // the app's private data. Copy the verified regular target's
                    // content and permission bits instead, never follow a symlink.
                    if(copyHardlinks){
                        val n=Files.size(real);require(n<=MAX_BYTES-total)
                        Files.newInputStream(real).use{input ->
                            Files.newOutputStream(h.path,java.nio.file.StandardOpenOption.CREATE_NEW).use { output ->
                                check(input.copyTo(output)==n){"Truncated hardlink copy"}
                            }
                        }
                        Files.setPosixFilePermissions(h.path,Files.getPosixFilePermissions(real,NOFOLLOW_LINKS))
                        total+=n
                    }else Files.createLink(h.path,real)
                    it.remove(); made = true
                }
            }
            require(made) { "Unresolved archive hard links" }
        }
        // Symlinks are guest paths (may be absolute), never traversed during extraction.
        syms.forEach { l ->
            directories(root,l.path.parent)
            require(!Files.exists(l.path,NOFOLLOW_LINKS))
            Files.createSymbolicLink(l.path,Paths.get(l.target))
        }
        dirs.entries.sortedByDescending { it.key.nameCount }.forEach { mode(it.key,it.value,true) }
        progress(count,total)
    }

    fun deleteTree(path: Path) {
        if (!Files.exists(path,NOFOLLOW_LINKS)) return
        if (Files.isDirectory(path,NOFOLLOW_LINKS)) {
            // Only use for app-controlled staging or explicit reset.
            Files.list(path).use { it.forEach { child -> deleteTree(child) } }
        }
        Files.deleteIfExists(path)
    }
}
